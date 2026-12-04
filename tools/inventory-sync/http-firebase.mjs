import { initializeApp,cert,deleteApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { getFirestore } from 'firebase-admin/firestore';
import { randomUUID } from 'node:crypto';

/** Route-scoped Firebase facade. No implicit ADC/CLI credentials or unrestricted SDK exposure. */
export function createReadOnlyFirebase({config,account}){
 if(!account)return null;
 if(Object.hasOwn(process.env,'FIRESTORE_EMULATOR_HOST')||Object.hasOwn(process.env,'FIREBASE_AUTH_EMULATOR_HOST'))throw Error('INVALID_CONFIGURATION');
 const app=initializeApp({projectId:config.projectId,credential:cert(account)},'http-'+randomUUID());
 const auth=getAuth(app),db=getFirestore(app);
 return Object.freeze({verifyIdToken:token=>auth.verifyIdToken(token,true),getUser:uid=>auth.getUser(uid),
  readProfile:async uid=>{const doc=await db.doc(`usuarios/${uid}`).get();return doc.exists?{role:doc.get('role'),estado:doc.get('estado')}:null;},
  setManagedUserRole:async(actorUid,userId,nextRole)=>{
   if(!['USER','ADMIN'].includes(nextRole)||!userId||userId.includes('/')||actorUid===userId)throw Error('ROLE_CHANGE_FORBIDDEN');
   const actor=await auth.getUser(actorUid),target=await auth.getUser(userId);
   const actorClaims=actor.customClaims??{},targetClaims=target.customClaims??{};
   if(actor.disabled||actorClaims.role!=='SUPER_ADMIN'||actorClaims.admin!==true||actorClaims.superAdmin!==true)throw Error('ROLE_CHANGE_FORBIDDEN');
   const profileRef=db.doc(`usuarios/${userId}`),actorRef=db.doc(`usuarios/${actorUid}`);
   const current=await profileRef.get(),currentRole=current.exists?current.get('role'):null;
   if(!current.exists)throw Error('USER_NOT_FOUND');
   if(!['USER','ADMIN'].includes(currentRole))throw Error('ROLE_CHANGE_FORBIDDEN');
   const claimsMatchRole=(claims,role)=>role==='USER'
    ? (claims.role===undefined||claims.role==='USER')&&claims.admin!==true&&claims.superAdmin!==true
    : role==='ADMIN'&&claims.role==='ADMIN'&&claims.admin===true&&claims.superAdmin!==true;
   const validateActor=async(tx,targetProfile,expectedRole)=>{
    const actorProfile=await tx.get(actorRef);
    const latestActor=await auth.getUser(actorUid),latestClaims=latestActor.customClaims??{};
    if(latestActor.disabled||latestClaims.role!=='SUPER_ADMIN'||latestClaims.admin!==true||latestClaims.superAdmin!==true||!actorProfile.exists||actorProfile.get('role')!=='SUPER_ADMIN'||actorProfile.get('estado')!=='ACTIVO')throw Error('ROLE_CHANGE_FORBIDDEN');
    if(!targetProfile.exists)throw Error('USER_NOT_FOUND');
    if(targetProfile.get('role')!==expectedRole)throw Error('ROLE_CHANGE_CONFLICT');
   };
   if(currentRole===nextRole){
    if(claimsMatchRole(targetClaims,nextRole))return {uid:userId,role:nextRole};
    const claimedRole=targetClaims.role??(targetClaims.admin===true||targetClaims.superAdmin===true?null:'USER');
    if(!claimsMatchRole(targetClaims,claimedRole))throw Error('ROLE_CLAIMS_MISMATCH');
    await db.runTransaction(async tx=>{const targetProfile=await tx.get(profileRef);await validateActor(tx,targetProfile,nextRole);});
    await auth.setCustomUserClaims(userId,{...targetClaims,role:nextRole,admin:nextRole==='ADMIN',superAdmin:false});
    return {uid:userId,role:nextRole};
   }
   if(!claimsMatchRole(targetClaims,currentRole)){
    if(!claimsMatchRole(targetClaims,nextRole))throw Error('ROLE_CLAIMS_MISMATCH');
    await db.runTransaction(async tx=>{
     const targetProfile=await tx.get(profileRef);await validateActor(tx,targetProfile,currentRole);
     tx.update(profileRef,{role:nextRole,actualizadoEn:new Date()});
    });
    return {uid:userId,role:nextRole};
   }
   await db.runTransaction(async tx=>{
    const targetProfile=await tx.get(profileRef);await validateActor(tx,targetProfile,currentRole);
    tx.update(profileRef,{role:nextRole,actualizadoEn:new Date()});
   });
   try{await auth.setCustomUserClaims(userId,{...targetClaims,role:nextRole,admin:nextRole==='ADMIN',superAdmin:false});}
   catch(error){
    await db.runTransaction(async tx=>{const targetProfile=await tx.get(profileRef);if(targetProfile.exists&&targetProfile.get('role')===nextRole)tx.update(profileRef,{role:currentRole,actualizadoEn:new Date()});}).catch(()=>{});
    throw error;
   }
   return {uid:userId,role:nextRole};
  },
  ...(config.automaticImportEnabled?{inventoryDb:db}:{}),
  close:async()=>{await db.terminate();await deleteApp(app);}});
}
