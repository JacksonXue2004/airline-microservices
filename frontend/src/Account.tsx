import {useState, type FormEvent} from 'react'

export type Session = {jwt:string,user:{email:string,role:string}}
export function readSession():Session|null {
  const saved=sessionStorage.getItem('airline.session')
  return saved ? JSON.parse(saved) : null
}
export function Account({session,change}:{session:Session|null,change:(s:Session|null)=>void}){
  const [signup,setSignup]=useState(false),[message,setMessage]=useState(''),[busy,setBusy]=useState(false)
  async function submit(event:FormEvent<HTMLFormElement>){
    event.preventDefault();setBusy(true);setMessage('')
    const form=new FormData(event.currentTarget)
    try{
      const res=await fetch(signup?'/auth/signup':'/auth/login',{method:'POST',headers:{'Content-Type':'application/json'},
        body:JSON.stringify(Object.fromEntries(form))})
      if(!res.ok)throw Error('Sign-in or registration failed ('+res.status+').')
      const result=await res.json()
      change({jwt:result.jwt,user:result.user})
    }catch(e){setMessage(String(e))}finally{setBusy(false)}
  }
  async function logout(){
    if(!session)return
    try{
      const res=await fetch('/auth/logout',{method:'POST',headers:{Authorization:'Bearer '+session.jwt}})
      if(!res.ok && res.status!==401)throw Error('Sign-out could not be confirmed. Please retry.')
      change(null);setMessage('')
    }catch(e){setMessage(String(e))}
  }
  if(session)return <div><p>{session.user.email}</p><button onClick={logout}>Sign out</button><p role="status">{message}</p></div>
  return <details open={location.pathname==='/admin'}><summary>Account access</summary>
    <form onSubmit={submit}>{signup&&<label>Full name<input required name="fullName"/></label>}
      <label>Email<input required type="email" name="email" autoComplete="username"/></label>
      <label>Password<input required type="password" name="password" autoComplete={signup?'new-password':'current-password'}/></label>
      <button disabled={busy}>{signup?'Create passenger account':'Sign in'}</button>
    </form><button onClick={()=>{setSignup(!signup);setMessage('')}}>{signup?'Use existing account':'Register as passenger'}</button><p role="status">{message}</p></details>
}
