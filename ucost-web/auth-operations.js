(function(root){
  'use strict';
  const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
  const key=(action,actor)=>'ucost.account-operation.'+action+'.'+encodeURIComponent(actor);
  function reserve(storage,action,actor,newUuid){
    const k=key(action,actor),old=storage.getItem(k);
    if(old&&uuid.test(old))return old;
    const id=newUuid();if(!uuid.test(id))throw Error('无法创建请求编号，请稍后重试');storage.setItem(k,id);return id;
  }
  function complete(storage,action,actor,id){const k=key(action,actor);if(storage.getItem(k)===id)storage.removeItem(k);}
  const api={reserve,complete};root.UCostAuthOperations=api;
  if(typeof module!=='undefined')module.exports=api;
})(typeof window!=='undefined'?window:globalThis);
