export const dashboard = nonce => `<!doctype html>
<html lang="id"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Brekay Music · Statistik</title>
<style nonce="${nonce}">
*{box-sizing:border-box}body{margin:0;color:#faf9ff;font:16px/1.5 system-ui,sans-serif;min-height:100vh;background:radial-gradient(ellipse 70% 55% at 20% -5%,#30204a,transparent),#0b0911}
main{max-width:1040px;padding:28px 24px;margin:auto}header,.row,.label{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}header{padding-bottom:26px;border-bottom:1px solid #ffffff1c}strong{font-size:21px;letter-spacing:-.9px;display:flex;align-items:center;gap:12px}
.badge{background:#ff91c91c;color:#ffa8d4;padding:6px 13px;border-radius:25px;font-size:13px;font-weight:650}
h1{font-size:clamp(28px,5vw,42px);line-height:1.15;margin:0 0 14px;letter-spacing:-1.6px}p,small,.muted{color:#c1bace;font-size:14px;margin:6px 0 20px}
.panel,article{background:#191620;border:1px solid #ffffff17;padding:24px;border-radius:21px}
form{max-width:450px;margin:12vh auto 24px}form h1{font-size:29px}label{font-size:14px;font-weight:600}
button,input{font:inherit;color:inherit;border-radius:14px;border:1px solid #ffffff30;min-height:46px;padding:10px 16px;background:#252032}input{width:100%;background:#0f0d15;margin:8px 0 18px}
button{font-size:14px;cursor:pointer;font-weight:680}button:hover{border-color:#ffa8d4}button:focus-visible,input:focus-visible{outline:2px solid #ff97d0}form button{width:100%;border:0;color:#180d1b;background:linear-gradient(115deg,#bf93ff,#ff97d0)}
#status{color:#ffa3bd;text-align:center}.grid{display:grid;gap:14px;grid-template-columns:repeat(4,1fr);margin:22px 0}
article b{display:block;font-size:42px;letter-spacing:-2px}article:first-child{background:linear-gradient(145deg,#4b2361,#281739);border-color:#bc80ff88}article:first-child b{color:#ffabd6}
h2{font-size:20px;letter-spacing:-.65px;margin:0 0 10px}#data{margin-top:46px}.track{display:flex;overflow:hidden;border-radius:20px;height:12px;background:#332c41;margin:16px 0 20px}.track div{background:#d2a3ff}.track div+div{background:#ff84c3}.hp{color:#d2a3ff}.tv{color:#ff84c3}
table{width:100%;border-collapse:collapse;font-size:14px;text-align:left;white-space:nowrap}td,th{padding:13px 9px;border-bottom:1px solid #ffffff12}th{color:#c7bdd6}td:nth-child(n+3),th:nth-child(n+3){text-align:right}
.scroll{overflow:auto}.panel+.panel{margin-top:16px}footer{font-size:13px;color:#b3a9c2;margin:22px 0 10px}#empty{text-align:center;padding:24px 0}
@media(max-width:720px){main{padding:20px 15px}.grid{grid-template-columns:1fr 1fr;gap:10px}.panel,article{padding:17px}strong{font-size:18px}form{margin-top:8vh}#data{margin-top:25px}}
</style></head>
<body><main>
<header><strong><svg width="36" height="40" viewBox="0 0 36 40" aria-hidden="true"><defs><linearGradient id="g" x1="0" x2="0.75" y1="1" y2="0"><stop stop-color="#7d61ff"/><stop offset="1" stop-color="#ff669e"/></linearGradient></defs><path fill="url(#g)" fill-rule="evenodd" d="M5 6Q6 1 13 1H25C38 1 38 15 30 19C39 24 34 39 20 39H8Q0 39 1 31ZM12 11L9 29L26 20Z"/></svg>Brekay Music</strong><span class="badge">Admin</span></header>
<form id="access" class="panel"><h1>Statistik perangkat</h1><p>Masukkan kunci admin untuk melihat aktivitas di HP dan TV.</p>
<label for="key">Kunci admin</label><input id="key" type="password" autocomplete="off" maxlength="80" required><button>Buka dashboard</button></form>
<div role="alert" id="status"></div>
<section hidden id="data">
<div class="row"><h1>Aktivitas perangkat</h1><div><button id="reload">Segarkan</button> <button id="out">Kunci</button></div></div>
<span class="muted" id="time"></span>
<div class="grid"><article>15 menit<b id="live"></b></article><article>24 jam<b id="day"></b></article><article>7 hari<b id="week"></b></article><article>30 hari<b id="month"></b></article></div>
<section class="panel"><h2>Perangkat aktif dalam 24 jam</h2><div class="track"><div id="phoneBar"></div><div id="tvBar"></div></div>
<div class="label"><span class="hp" id="hp"></span><span class="tv" id="tv"></span></div></section>
<section class="panel"><h2>Versi aplikasi</h2><div class="scroll"><table><thead><tr><th>Perangkat</th><th>Versi</th><th>15 menit</th><th>24 jam</th><th>7 hari</th><th>30 hari</th></tr></thead><tbody id="groups"></tbody></table></div>
<div hidden id="empty">Belum ada perangkat yang membagikan statistik.</div></section>
<footer>Hanya instalasi yang mengaktifkan statistik. Satu orang bisa memakai beberapa perangkat. Setiap instalasi dihitung sekali per rentang waktu berdasarkan aktivitas terakhir di layar.</footer>
</section></main>
<script nonce="${nonce}">
const el=id=>document.getElementById(id), fmt=n=>n.toLocaleString('id-ID')
let token='',epoch=0
function lock(){epoch++;token='';el('key').value='';el('data').hidden=true;el('access').hidden=false;el('groups').replaceChildren();el('status').textContent=''}
async function load(){
 const ticket=++epoch
 try{
  const res=await fetch('/summary',{method:'POST',headers:{Authorization:'Bearer '+token}})
  if(ticket!==epoch)return
  if(res.status===401){lock();el('status').textContent='Kunci admin tidak sesuai.';return}
  if(!res.ok)throw Error()
  const {groups,now}=await res.json()
  if(ticket!==epoch)return
  el('access').hidden=true;el('key').value='';el('data').hidden=false;el('status').textContent=''
  el('time').textContent='Diperbarui '+new Date(now*1000).toLocaleString('id-ID',{timeZone:'Asia/Jakarta'})+' WIB · Otomatis setiap menit'
  const sum=(k,d)=>groups.reduce((n,g)=>n+(!d||d===g.device?g[k]:0),0)
  for(const k of ['live','day','week','month'])el(k).textContent=fmt(sum(k))
  const hp=sum('day','HP'),tv=sum('day','TV')
  el('phoneBar').style.flex=hp;el('tvBar').style.flex=tv
  el('hp').textContent='●  HP   '+fmt(hp);el('tv').textContent='●  TV   '+fmt(tv)
  el('empty').hidden=groups.length>0;el('groups').replaceChildren()
  for(const g of groups){const tr=el('groups').insertRow();for(const k of ['device','version','live','day','week','month'])tr.insertCell().textContent=fmt(g[k])}
 } catch {if(ticket===epoch)el('status').textContent='Gagal memuat statistik. Coba lagi.'}
}
el('access').onsubmit=e=>{e.preventDefault();token=el('key').value.trim();load()}
el('out').onclick=lock;el('reload').onclick=load
setInterval(()=>{if(token&&!document.hidden&&!el('data').hidden)load()},60000)
window.addEventListener('pagehide',lock)
</script></body></html>`
