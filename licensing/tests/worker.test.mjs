import test from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {readFileSync} from 'node:fs';
import worker,{verifiedPayment} from '../worker/index.mjs';
const PRICE=88000;
class D1 {
 constructor(){this.db=new DatabaseSync(':memory:');this.db.exec(readFileSync(new URL('../worker/schema.sql',import.meta.url),'utf8'));}
 prepare(sql){const db=this.db;return {bind(...args){const s=db.prepare(sql);return {first:async()=>s.get(...args)??null,all:async()=>({results:s.all(...args)}),run:async()=>({meta:{changes:Number(s.run(...args).changes)}}),_run:()=>({meta:{changes:Number(s.run(...args).changes)}})}}};}
 async batch(ss){this.db.exec('BEGIN');try{const r=ss.map(s=>s._run());this.db.exec('COMMIT');return r;}catch(e){this.db.exec('ROLLBACK');throw e;}}
}
const key=await crypto.subtle.generateKey({name:'RSASSA-PKCS1-v1_5',modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:'SHA-256'},true,['sign','verify']);
const priv=Buffer.from(await crypto.subtle.exportKey('pkcs8',key.privateKey)).toString('base64');
const env={DB:new D1(),LICENSE_PRIVATE_KEY:priv,ADMIN_TOKEN:'a'.repeat(48),RATE_SECRET:'b'.repeat(48),QPAY_CLIENT_ID:'test',QPAY_CLIENT_SECRET:'test',QPAY_INVOICE_CODE:'TEST',QPAY_MODE:'sandbox',PUBLIC_BASE_URL:'https://test.example'};
const a='a'.repeat(64),b='b'.repeat(64);
async function api(path,data={},admin=false){const q=await worker.fetch(new Request('https://test.example'+path,{method:'POST',headers:{'Content-Type':'application/json',...(admin?{Authorization:'Bearer '+env.ADMIN_TOKEN}:{})},body:JSON.stringify(data)}),env);return {status:q.status,data:await q.json()};}
test('48h server trial survives reinstall and rejects clock data',async()=>{
 const x=await api('/api/status',{device:a,trial_until:0}),y=await api('/api/status',{device:a});
 assert.equal(x.data.status,'trial');assert(x.data.trial_until-x.data.server_time<=172800000&&x.data.trial_until-x.data.server_time>172799000);assert.equal(x.data.trial_until,y.data.trial_until);
 const [p,s]=x.data.receipt.split('.');assert(await crypto.subtle.verify('RSASSA-PKCS1-v1_5',key.publicKey,Buffer.from(s,'base64url'),Buffer.from(p)));
 env.DB.db.prepare('UPDATE devices SET trial_until=? WHERE id=?').run(Date.now()-1000,a);
 assert.equal((await api('/api/status',{device:a})).data.status,'expired');
});
test('admin requires authentication, serial is device-bound, repeat redeem and reinstall restore',async()=>{
 await api('/api/status',{device:b});
 assert.equal((await api('/api/admin/serial',{device:a})).status,401);
 const k=(await api('/api/admin/serial',{device:a},true)).data.key;
 assert.equal((await api('/api/redeem',{device:b,key:k})).status,403);
 assert.equal((await api('/api/redeem',{device:a,key:k})).data.status,'active');
 assert.equal((await api('/api/redeem',{device:a,key:k})).data.status,'active');
 assert.equal((await api('/api/status',{device:a})).data.status,'active');
 assert.equal((await api('/api/status',{device:b})).data.status,'trial');
});
test('QPay exact amount, paid status, currency and count are required',()=>{
 const p={payment_id:'p1',payment_status:'PAID',payment_amount:PRICE,payment_currency:'MNT'};
 const r={count:1,paid_amount:PRICE,rows:[p]};
 assert.equal(verifiedPayment(r),'p1');
 for(const v of [{...r,paid_amount:1},{...r,count:2},{...r,rows:[{...p,payment_currency:'USD'}]},{...r,rows:[{...p,payment_status:'FAILED'}]},{...r,rows:[{...p,payment_amount:1}]}])assert.equal(verifiedPayment(v),null);
});
test('QPay invoice and callback: unpaid cannot activate, duplicate callback is idempotent',async()=>{
 const d='c'.repeat(64);await api('/api/status',{device:d});
 const old=globalThis.fetch; let paid=false, creates=0;
 globalThis.fetch=async (url,opts)=>{
  if(url.endsWith('/v2/auth/token'))return Response.json({access_token:'test'});
  if(url.endsWith('/v2/invoice')){creates++;const x=JSON.parse(opts.body);assert.equal(x.amount,PRICE);return Response.json({invoice_id:'q1',qr_image:'aGVsbG8='});}
  if(url.endsWith('/v2/payment/check'))return Response.json(paid?{count:1,paid_amount:PRICE,rows:[{payment_id:'p1',payment_status:'PAID',payment_amount:PRICE,payment_currency:'MNT'}]}:{count:0,paid_amount:0,rows:[]});
  throw Error('unexpected URL');
 };
 try{
 const x=await api('/api/invoice',{device:d}),y=await api('/api/invoice',{device:d});
 assert.equal(x.data.invoice_id,y.data.invoice_id);assert.equal(creates,1);
 assert.notEqual((await api('/api/check',{device:d})).data.status,'active');
 const cb=env.DB.db.prepare('SELECT callback_token FROM invoices WHERE device_id=?').get(d).callback_token;
 paid=true;assert.equal((await api('/api/qpay/callback/'+cb)).status,200);
 assert.equal((await api('/api/qpay/callback/'+cb)).status,200);
 assert.equal((await api('/api/status',{device:d})).data.status,'active');
 assert.equal(env.DB.db.prepare('SELECT COUNT(*) n FROM payments').get().n,1);
 }finally{globalThis.fetch=old;}
});
