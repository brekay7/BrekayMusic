import {test} from 'node:test'
import assert from 'node:assert/strict'
import {DatabaseSync} from 'node:sqlite'
import {createHash, randomBytes, randomUUID} from 'node:crypto'
import {readFileSync} from 'node:fs'
import worker, {handle} from './worker.mjs'

const db = new DatabaseSync(':memory:')
db.exec(readFileSync(new URL('./schema.sql',import.meta.url),'utf8'))
const secret = randomBytes(32).toString('hex')
const env = {
  ADMIN_SHA256:createHash('sha256').update(secret).digest('hex'),
  LIMIT:{limit:()=>({success:true})},
  DB:{prepare:sql=>({bind:(...args)=>({
    all:()=>({results:db.prepare(sql).all(...args)}),
    run:()=>db.prepare(sql).run(...args)
  })})}
}
const now=1800000000
function post(path,obj,at=now,auth='') {
  const body=JSON.stringify(obj)
  return handle(new Request('https://example.test/'+path,{method:'POST',headers:{
    'Content-Type':'application/json','Content-Length':String(body.length),Authorization:'Bearer '+auth
  },body}),env,at)
}
test('no public data, no extra fields or device identifiers',async()=>{
  assert.equal((await post('summary',{})).status,401)
  assert.equal((await post('activity',{device:'HP',version:'0.14.0',id:randomUUID(),name:'private'})).status,400)
  assert.equal((await post('activity',{device:'TV',version:'0.14.0',id:'123'})).status,400)
})
test('one row per installation, moving time windows, cleanup',async()=>{
  const item={device:'TV',version:'0.14.0',id:randomUUID()}
  assert.equal((await post('activity',item,now-5000)).status,204)
  assert.equal((await post('activity',item)).status,204)
  assert.equal((await post('activity',{...item,device:'HP',id:randomUUID()},now-90000)).status,204)
  const response=await (await post('summary',{},now,secret)).json()
  assert.equal(response.groups.length,2)
  assert.deepEqual(response.groups.find(r=>r.device==='HP'),{device:'HP',version:'0.14.0',live:0,day:0,week:1,month:1})
  assert.deepEqual(response.groups.find(r=>r.device==='TV'),{device:'TV',version:'0.14.0',live:1,day:1,week:1,month:1})
  assert(!JSON.stringify(response).includes(item.id))
  await worker.scheduled({scheduledTime:(now+31*86400)*1000},env)
  assert.equal(db.prepare('select count(*) n from activity').get().n,0)
})
