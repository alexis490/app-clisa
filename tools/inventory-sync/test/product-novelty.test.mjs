import test from 'node:test';
import assert from 'node:assert/strict';
import { createAutomaticImport } from '../automatic-import.mjs';

class Snapshot {
 constructor(ref,data){this.ref=ref;this.id=ref.id;this._data=data;this.exists=data!==undefined;}
 get(field){return this._data?.[field];}
 data(){return this._data;}
}
class Ref {
 constructor(db,path){this.db=db;this.path=path;this.id=path.split('/').at(-1);}
 collection(name){return new Query(this.db,`${this.path}/${name}`);}
 async get(){return new Snapshot(this,this.db.rows.get(this.path));}
}
class Query {
 constructor(db,path){this.db=db;this.path=path;this.filters=[];this.pageSize=Infinity;this.cursor=null;}
 doc(id){return new Ref(this.db,`${this.path}/${id}`);}
 where(field,op,value){this.filters.push([String(field),op,value]);return this;}
 limit(count){this.pageSize=count;return this;}
 startAfter(snapshot){this.cursor=snapshot.id;return this;}
 async get(){
  const prefix=`${this.path}/`,depth=prefix.split('/').length;
  let docs=[...this.db.rows.entries()].filter(([path])=>path.startsWith(prefix)&&path.split('/').length===depth)
   .map(([path,data])=>new Snapshot(new Ref(this.db,path),data));
  docs=docs.filter(doc=>this.filters.every(([field,op,value])=>{
   const actual=field==='__name__'?doc.id:doc.get(field);
   return op==='in'?value.includes(actual):op==='=='?actual===value:false;
  })).sort((a,b)=>a.id.localeCompare(b.id));
  if(this.cursor)docs=docs.filter(doc=>doc.id>this.cursor);
  docs=docs.slice(0,this.pageSize);return {docs,size:docs.length,empty:docs.length===0};
 }
}
class MemoryDb {
 constructor(){this.rows=new Map();}
 collection(name){return new Query(this,name);}
 doc(path){return new Ref(this,path);}
 async runTransaction(callback){return callback({
  getAll:async(...refs)=>Promise.all(refs.map(ref=>ref.get())),
  set:(ref,data)=>this.rows.set(ref.path,{...data})
 });}
}

test('revisión de novedad persiste por usuario y se reactiva con una nueva importación',async()=>{
 const db=new MemoryDb(),actor={uid:'admin-a',role:'ADMIN'},other={uid:'admin-b',role:'ADMIN'};
 db.rows.set('novedades_productos/p1',{productoId:'p1',categoriaId:'cat1',importacionId:'import-1',tipo:'NUEVO'});
 const api=createAutomaticImport({db});
 assert.deepEqual(await api.pendingProducts(actor,['p1']),['p1']);
 assert.deepEqual(await api.pendingCategories(actor,['cat1']),['cat1']);
 assert.equal(await api.markProductReviewed(actor,'p1'),true);
 assert.deepEqual(await api.pendingProducts(actor,['p1']),[]);
 assert.deepEqual(await api.pendingProducts(other,['p1']),['p1']);
 assert.deepEqual(await api.pendingCategories(actor,['cat1']),[]);
 assert.deepEqual(await api.pendingCategories(other,['cat1']),['cat1']);
 db.rows.set('novedades_productos/p1',{productoId:'p1',categoriaId:'cat1',importacionId:'import-2',tipo:'ACTUALIZADO'});
 const restored=createAutomaticImport({db});
 assert.deepEqual(await restored.pendingProducts(actor,['p1']),['p1']);
 assert.deepEqual(await restored.pendingProducts(other,['p1']),['p1']);
 await restored.markProductReviewed(actor,'p1');
 assert.deepEqual(await restored.pendingCategories(actor,['cat1']),[]);
 assert.deepEqual(await restored.pendingCategories(other,['cat1']),['cat1']);
 await assert.rejects(restored.markProductReviewed({uid:'user',role:'USER'},'p1'),/FORBIDDEN/);
});
