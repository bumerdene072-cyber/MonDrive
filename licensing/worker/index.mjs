const PRICE = 88000, TRIAL = 48 * 3600_000;
const HEADERS = {'Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','X-Frame-Options':'DENY','Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"};
const enc = new TextEncoder();
const b64url = bytes => btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/=/g,'').replace(/\+/g,'-').replace(/\//g,'_');
const bytes = text => Uint8Array.from(atob(text.replace(/-/g,'+').replace(/_/g,'/')), c=>c.charCodeAt(0));
const random = n => b64url(crypto.getRandomValues(new Uint8Array(n)));
const json = (x,status=200) => new Response(JSON.stringify(x),{status,headers:{...HEADERS,'Content-Type':'application/json; charset=utf-8'}});
const text = (x,type,status=200) => new Response(x,{status,headers:{...HEADERS,'Content-Type':type}});
class ApiError extends Error { constructor(status,message){super(message);this.status=status;} }
const fail = (status,msg)=>{throw new ApiError(status,msg)};
const stmt = (env, sql,...args) => env.DB.prepare(sql).bind(...args);
const now = () => Date.now();
async function sha(s){return [...new Uint8Array(await crypto.subtle.digest('SHA-256',enc.encode(s)))].map(v=>v.toString(16).padStart(2,'0')).join('');}
async function safeEqual(a,b) { if(typeof a!=='string'||typeof b!=='string'||!a||!b)return false; const x=await sha(a),y=await sha(b);let diff=0;for(let i=0;i<x.length;i++)diff|=x.charCodeAt(i)^y.charCodeAt(i);return diff===0; }
function deviceId(value) { if(typeof value!=='string'||!/^[a-f0-9]{64}$/.test(value))fail(400,'Төхөөрөмжийн код буруу');return value; }
async function body(req) { const s=await req.text();if(s.length>4096)fail(413,'Хүсэлт хэт том');try{const x=JSON.parse(s);if(!x||typeof x!=='object'||Array.isArray(x))throw Error();return x;}catch{fail(400,'Хүсэлт буруу');} }
async function limit(env,req,scope,max=60) { const ip=req.headers.get('CF-Connecting-IP')||'local';const window=Math.floor(now()/60_000);const bucket=await sha(env.RATE_SECRET+'|'+ip+'|'+scope+'|'+window);
 const row=await stmt(env,'INSERT INTO limits(bucket,count,expires_at) VALUES(?,1,?) ON CONFLICT(bucket) DO UPDATE SET count=count+1 RETURNING count',bucket,(window+2)*60_000).first();if(row.count>max)fail(429,'Хэт олон хүсэлт. Дараа дахин оролдоно уу'); }
async function register(env,id) {const t=now();await stmt(env,'INSERT INTO devices(id,first_seen,trial_until,last_seen) VALUES(?,?,?,?) ON CONFLICT(id) DO UPDATE SET last_seen=excluded.last_seen',id,t,t+TRIAL,t).run();return await stmt(env,'SELECT * FROM devices WHERE id=?',id).first();}
function state(d,t=now()) {return d.activated_at!==null?'active':t<d.trial_until?'trial':'expired';}
async function receipt(env,d){const t=now();const status=state(d,t);const payload={v:1,device:d.id,status,server_time:t,trial_until:d.trial_until};
 const data=b64url(enc.encode(JSON.stringify(payload)));const key=await crypto.subtle.importKey('pkcs8',bytes(env.LICENSE_PRIVATE_KEY),{name:'RSASSA-PKCS1-v1_5',hash:'SHA-256'},false,['sign']);
 const sig=await crypto.subtle.sign('RSASSA-PKCS1-v1_5',key,enc.encode(data));return {...payload,price:PRICE,currency:'MNT',receipt:data+'.'+b64url(sig)};}
function configured(env) { if(!env.DB||!env.LICENSE_PRIVATE_KEY||!env.RATE_SECRET||env.RATE_SECRET.length<32)fail(503,'Лицензийн сервер тохиргоо дутуу'); }
function qpayConfig(env){if(!env.QPAY_CLIENT_ID||!env.QPAY_CLIENT_SECRET||!env.QPAY_INVOICE_CODE)fail(503,'QPay холболт хараахан идэвхгүй');if(!['sandbox','production'].includes(env.QPAY_MODE))fail(503,'QPay орчин тохируулаагүй');return env.QPAY_MODE==='production'?'https://merchant.qpay.mn':'https://merchant-sandbox.qpay.mn';}
async function upstream(env,path,bodyValue,auth){const root=qpayConfig(env);const res=await fetch(root+path,{method:'POST',headers:{'Content-Type':'application/json','Authorization':auth},body:JSON.stringify(bodyValue??{}),signal:AbortSignal.timeout(12000)});if(!res.ok)fail(502,'QPay хүсэлт амжилтгүй');try{return await res.json();}catch{fail(502,'QPay хариу буруу');}}
async function token(env) {const basic=btoa(env.QPAY_CLIENT_ID+':'+env.QPAY_CLIENT_SECRET);const r=await upstream(env,'/v2/auth/token',{},'Basic '+basic);if(typeof r.access_token!=='string'||!r.access_token)fail(502,'QPay нэвтрэлт амжилтгүй');return 'Bearer '+r.access_token;}
function invoiceView(i){return {invoice_id:i.id,state:i.state,amount:PRICE,currency:'MNT',qr_image:i.state==='pending'?i.qr_image:null};}
async function createInvoice(env,d){if(state(d)==='active')return {state:'paid',amount:PRICE,currency:'MNT'};
 qpayConfig(env);if(!env.PUBLIC_BASE_URL||!/^https:\/\/[a-z0-9.-]+(?::443)?$/i.test(env.PUBLIC_BASE_URL))fail(503,'QPay callback тохиргоо дутуу');
 const existing=await stmt(env,'SELECT * FROM invoices WHERE device_id=?',d.id).first();if(existing)return invoiceView(existing);
 const id=crypto.randomUUID().replace(/-/g,''), cb=random(32);
 const inserted=await stmt(env,"INSERT OR IGNORE INTO invoices(id,device_id,amount,currency,callback_token,state,created_at) VALUES(?,?,?,'MNT',?,'creating',?)",id,d.id,PRICE,cb,now()).run();
 if(inserted.meta.changes!==1)return invoiceView(await stmt(env,'SELECT * FROM invoices WHERE device_id=?',d.id).first());
 try{const auth=await token(env);const q=await upstream(env,'/v2/invoice',{invoice_code:env.QPAY_INVOICE_CODE,sender_invoice_no:id,invoice_receiver_code:d.id.slice(0,32),invoice_description:'MonDrive license',amount:PRICE,allow_partial:false,allow_exceed:false,enable_expiry:false,callback_url:env.PUBLIC_BASE_URL+'/api/qpay/callback/'+cb},auth);
 const qr=typeof q.qr_image==='string'?q.qr_image.replace(/^data:image\/png;base64,/,''):'';
 if(typeof q.invoice_id!=='string'||!q.invoice_id||!/^[A-Za-z0-9+/=]+$/.test(qr)||qr.length>350000)throw Error('bad QPay invoice');
 await stmt(env,"UPDATE invoices SET qpay_id=?,qr_image=?,state='pending' WHERE id=? AND state='creating'",q.invoice_id,qr,id).run();
 }catch{await stmt(env,"UPDATE invoices SET state='review' WHERE id=? AND state='creating'",id).run();fail(502,'Нэхэмжлэх үүсгэлт баталгаажаагүй. Давхар төлбөрөөс сэргийлж админд хандана уу');}
 return invoiceView(await stmt(env,'SELECT * FROM invoices WHERE id=?',id).first());}
export function verifiedPayment(result) {
 // Require one fully paid MNT transaction and exact amount from the provider.
 if(!result||!Array.isArray(result.rows)||Number(result.count)!==1||result.rows.length!==1||Number(result.paid_amount)!==PRICE)return null;
 const p=result.rows[0];
 if(p.payment_status!=='PAID'||Number(p.payment_amount)!==PRICE||p.payment_currency!=='MNT'||typeof p.payment_id!=='string'||!p.payment_id)return null;
 return p.payment_id;
}
async function verifyInvoice(env,i){if(!i||i.state==='paid'||!i.qpay_id)return i;
 const r=await upstream(env,'/v2/payment/check',{object_type:'INVOICE',object_id:i.qpay_id,offset:{page_number:1,page_limit:10}},await token(env));const pid=verifiedPayment(r);
 if(pid){const t=now();await env.DB.batch([
 stmt(env,'INSERT OR IGNORE INTO payments(qpay_payment_id,invoice_id,amount,verified_at) VALUES(?,?,?,?)',pid,i.id,PRICE,t),
 stmt(env,"UPDATE invoices SET state='paid',paid_at=COALESCE(paid_at,?) WHERE id=? AND EXISTS(SELECT 1 FROM payments WHERE invoice_id=? AND qpay_payment_id=?)",t,i.id,i.id,pid),
 stmt(env,"UPDATE devices SET activated_at=COALESCE(activated_at,?),activation_source=COALESCE(activation_source,'qpay') WHERE id=? AND EXISTS(SELECT 1 FROM invoices WHERE id=? AND state='paid')",t,i.device_id,i.id)
 ]);}
 return await stmt(env,'SELECT * FROM invoices WHERE id=?',i.id).first();}
async function redeem(env,d,key){if(typeof key!=='string'||!/^MD-[A-Z0-9_-]{20,60}$/i.test(key.trim()))fail(400,'Serial key буруу');const h=await sha(key.trim().toUpperCase());const t=now();
 const r=await env.DB.batch([
 stmt(env,'UPDATE serials SET redeemed_at=? WHERE key_hash=? AND device_id=? AND redeemed_at IS NULL AND expires_at>?',t,h,d.id,t),
 stmt(env,"UPDATE devices SET activated_at=COALESCE(activated_at,?),activation_source=COALESCE(activation_source,'serial') WHERE id=? AND EXISTS(SELECT 1 FROM serials WHERE key_hash=? AND device_id=? AND redeemed_at IS NOT NULL)",t,d.id,h,d.id)
 ]);
 const updated=await stmt(env,'SELECT * FROM devices WHERE id=?',d.id).first();if(state(updated)!=='active')fail(403,'Serial key буруу, хугацаа дууссан эсвэл өөр машинд зориулсан');return receipt(env,updated);}
async function adminAuth(env,req){if(!env.ADMIN_TOKEN||env.ADMIN_TOKEN.length<32)fail(503,'Админ тохиргоо дутуу');if(!await safeEqual(req.headers.get('Authorization'),'Bearer '+env.ADMIN_TOKEN))fail(401,'Админ нэвтрэх түлхүүр буруу');}
async function createSerial(env,x){const id=deviceId(x.device);const d=await stmt(env,'SELECT * FROM devices WHERE id=?',id).first();if(!d)fail(404,'Машин эхлээд MonDrive-г нээгээд бүртгүүлнэ үү');if(state(d)==='active')fail(409,'Энэ машин идэвхтэй');
 const key='MD-'+random(20).toUpperCase(),t=now(),h=await sha(key);await stmt(env,'INSERT INTO serials(key_hash,device_id,created_at,expires_at,note) VALUES(?,?,?,?,?)',h,id,t,t+30*86400_000,String(x.note??'').slice(0,200)).run();return {key,device:id,expires_at:t+30*86400_000};}
const ADMIN_HTML = `<!doctype html><html lang="mn"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>MonDrive Админ</title><link rel="stylesheet" href="/admin.css"><main><h1>MonDrive · Лиценз</h1><section id="login"><label for="token">Админ түлхүүр</label><input id="token" type="password" autocomplete="current-password"><button id="enter">Нэвтрэх</button></section><p id="notice" role="status"></p><section id="panel" hidden><div class="grid" id="stats"></div><h2>Serial key үүсгэх</h2><label for="device">Машины код</label><input id="device" placeholder="64 тэмдэгттэй код"><label for="note">Тэмдэглэл</label><input id="note" maxlength="200"><button id="issue">Түлхүүр үүсгэх</button><output id="serial"></output><button id="copy" hidden>Хуулах</button><h2>Төхөөрөмжүүд</h2><button id="refresh">Шинэчлэх</button><div class="scroll"><table><thead><tr><th>Төхөөрөмж</th><th>Төлөв</th><th>48 цаг дуусах</th><th>Идэвхжүүлсэн</th><th>Төлбөр</th></tr></thead><tbody id="devices"></tbody></table></div><button id="exit">Гарах</button></section></main><script src="/admin.js" defer></script></html>`;
const ADMIN_CSS = `*{box-sizing:border-box}body{margin:0;background:#10191b;color:#f3f7f6;font:16px system-ui}main{max-width:1050px;margin:auto;padding:24px}h1{font-size:28px}h2{margin-top:32px}label{display:block;margin:12px 0 6px}input,button{padding:12px;border-radius:8px;font:inherit}input{display:block;width:100%;background:#1b282b;color:white;border:1px solid #50635e}button{background:#f0a83c;border:0;color:#10191b;font-weight:700;margin:12px 8px 12px 0;cursor:pointer}output{display:block;overflow-wrap:anywhere;color:#f0a83c;font-weight:bold}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(145px,1fr));gap:12px}.grid div{background:#1b282b;padding:14px;border-radius:10px}.scroll{overflow:auto}table{border-collapse:collapse;width:100%}td,th{text-align:left;padding:12px;border-bottom:1px solid #354440}td:first-child{max-width:240px;overflow-wrap:anywhere}#notice{min-height:24px}[hidden]{display:none!important}`;
const ADMIN_JS = `(()=>{const $=id=>document.getElementById(id);let auth='',lastKey='';const msg=t=>$('notice').textContent=t;async function api(path,data){const r=await fetch('/api/admin/'+path,{method:'POST',headers:{'Content-Type':'application/json','Authorization':'Bearer '+auth},body:JSON.stringify(data||{})});const j=await r.json();if(!r.ok)throw Error(j.error||'Алдаа');return j;}const dt=x=>x?new Date(x).toLocaleString('mn-MN',{timeZone:'Asia/Ulaanbaatar'}):'—';async function refresh(){const x=await api('list');$('stats').replaceChildren();for(const [k,v] of [['Нийт төхөөрөмж',x.stats.total],['Идэвхтэй',x.stats.active],['Туршилт',x.stats.trial],['Хугацаа дууссан',x.stats.expired],['QPay орлого',x.stats.revenue+' ₮']]){const d=document.createElement('div');d.textContent=k+': '+v;$('stats').append(d)}$('devices').replaceChildren();for(const d of x.devices){const tr=document.createElement('tr');for(const v of [d.id,{active:'Идэвхтэй',trial:'Туршилт',expired:'Дууссан'}[d.status],dt(d.trial_until),dt(d.activated_at),d.invoice_state||'—']){const td=document.createElement('td');td.textContent=v;tr.append(td)}tr.onclick=()=>{$('device').value=d.id};$('devices').append(tr)}}$('enter').onclick=async()=>{auth=$('token').value;try{await refresh();$('token').value='';$('login').hidden=true;$('panel').hidden=false;msg('')}catch(e){auth='';msg(e.message)}};$('refresh').onclick=()=>refresh().catch(e=>msg(e.message));$('issue').onclick=async()=>{try{const x=await api('serial',{device:$('device').value.trim(),note:$('note').value});lastKey=x.key;$('serial').textContent=lastKey;$('copy').hidden=false;msg('Тухайн машинд 30 хоногийн дотор ашиглах нэг удаагийн түлхүүр');await refresh()}catch(e){msg(e.message)}};$('copy').onclick=()=>navigator.clipboard.writeText(lastKey).then(()=>msg('Хуулагдсан'),()=>msg('Түлхүүрийг гараар хуулна уу'));$('exit').onclick=()=>location.reload()})();`;
async function adminList(env){const t=now();const d=await stmt(env,"SELECT d.*,i.state AS invoice_state FROM devices d LEFT JOIN invoices i ON d.id=i.device_id ORDER BY d.first_seen DESC LIMIT 500").all();const stats=await stmt(env,"SELECT COUNT(*) total, COALESCE(SUM(activated_at IS NOT NULL),0) active, COALESCE(SUM(activated_at IS NULL AND trial_until>?),0) trial, COALESCE(SUM(activated_at IS NULL AND trial_until<=?),0) expired FROM devices",t,t).first();const sales=await stmt(env,'SELECT COALESCE(SUM(amount),0) revenue FROM payments').first();return {stats:{...stats,...sales},devices:d.results.map(x=>({...x,status:state(x,t)}))};}
export default {async fetch(req,env){try{
 const url=new URL(req.url),path=url.pathname;
 if(req.method==='GET'&&path==='/health')return json({ok:true});
 if(req.method==='GET'&&path==='/admin')return text(ADMIN_HTML,'text/html; charset=utf-8');
 if(req.method==='GET'&&path==='/admin.css')return text(ADMIN_CSS,'text/css; charset=utf-8');
 if(req.method==='GET'&&path==='/admin.js')return text(ADMIN_JS,'text/javascript; charset=utf-8');
 if(req.method!=='POST'&&!(req.method==='GET'&&path.startsWith('/api/qpay/callback/')))fail(405,'Хүсэлт дэмжихгүй');
 configured(env);
 if(path.startsWith('/api/qpay/callback/')){const cb=path.split('/').at(-1);if(!/^[A-Za-z0-9_-]{43}$/.test(cb))fail(404,'Not found');const i=await stmt(env,'SELECT * FROM invoices WHERE callback_token=?',cb).first();if(!i)fail(404,'Not found');if(!i.qpay_id)fail(503,'Retry');await verifyInvoice(env,i);return json({ok:true});}
 if(path.startsWith('/api/admin/')){await limit(env,req,'admin',30);await adminAuth(env,req);const x=await body(req);
 if(path==='/api/admin/list')return json(await adminList(env));if(path==='/api/admin/serial')return json(await createSerial(env,x));fail(404,'Not found');}
 if(!['/api/status','/api/invoice','/api/check','/api/redeem'].includes(path))fail(404,'Not found');
 await limit(env,req,path,path==='/api/status'?120:path==='/api/check'?10:8);
 const x=await body(req),id=deviceId(x.device),d=await register(env,id);
 if(path==='/api/status')return json(await receipt(env,d));
 if(path==='/api/invoice')return json(await createInvoice(env,d));
 if(path==='/api/redeem')return json(await redeem(env,d,x.key));
 const i=await stmt(env,'SELECT * FROM invoices WHERE device_id=?',id).first();if(i&&i.state==='pending')await verifyInvoice(env,i);
 return json(await receipt(env,await stmt(env,'SELECT * FROM devices WHERE id=?',id).first()));
 }catch(e){return e instanceof ApiError?json({error:e.message},e.status):json({error:'Серверийн түр алдаа. Дараа дахин оролдоно уу'},503);}},
 async scheduled(_event,env){await stmt(env,'DELETE FROM limits WHERE expires_at < ?',now()).run();}
};
