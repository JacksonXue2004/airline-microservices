import {useEffect,useState} from 'react'
import type {Session} from './Account'
import {openCheckout} from './Razorpay'

type Trip={id:string,flightId:number,flightNumber:string,departure:string,fareUsd:number,expiresAt:string,state:string}

export function Reserve({flightId,session,onChanged}:{flightId:number,session:Session|null,onChanged:()=>void}){
  const [busy,setBusy]=useState(false),[notice,setNotice]=useState('')
  async function hold(){
    if(!session)return
    const storageKey='airline.hold.'+session.user.email+'.'+flightId
    const key=sessionStorage.getItem(storageKey) || crypto.randomUUID()
    sessionStorage.setItem(storageKey,key)
    setBusy(true)
    try{
      const res=await fetch('/api/bookings',{method:'POST',headers:{Authorization:'Bearer '+session.jwt,
        'Content-Type':'application/json','Idempotency-Key':key},body:JSON.stringify({flightId})})
      if(res.status===409){sessionStorage.removeItem(storageKey);setNotice('Seat unavailable or hold expired.');onChanged();return}
      if(!res.ok)throw Error('Reservation not confirmed ('+res.status+'). Retry to check the same request.')
      const trip:Trip=await res.json()
      setNotice('Held until '+new Date(trip.expiresAt).toLocaleTimeString());onChanged()
    }catch(err){setNotice(String(err))}finally{setBusy(false)}
  }
  return <><button disabled={busy||session?.user.role!=='ROLE_USER'} onClick={hold}>{busy?'Checking…':'Hold one seat'}</button><small role="status">{notice}</small></>
}

export function Trips({session,revision}:{session:Session,revision:number}){
  const [paying,setPaying]=useState(''),[notice,setNotice]=useState(''),[paymentRevision,refreshPayments]=useState(0)
  const [mode,setMode]=useState('')
  useEffect(()=>{
    const abort=new AbortController()
    async function loadMode(){
      try{
        const res=await fetch('/api/payments/mode',{headers:{Authorization:'Bearer '+session.jwt},signal:abort.signal})
        if(res.ok)setMode((await res.json()).mode)
        else setMode('')
      }catch{if(!abort.signal.aborted)setMode('')}
    }
    void loadMode()
    const timer=setInterval(loadMode,15000)
    return ()=>{abort.abort();clearInterval(timer)}
  },[session.jwt])
  async function pay(id:string){
    setPaying(id);setNotice('')
    try {
      if(mode==='razorpay-test'){
        setNotice(await openCheckout(id,session.jwt))
        refreshPayments(v=>v+1)
        return
      }
      const res=await fetch('/api/payments/'+id+'?outcome=SUCCESS',{method:'POST',headers:{Authorization:'Bearer '+session.jwt}})
      if(!res.ok)throw Error('Payment could not be confirmed ('+res.status+').')
      const receipt=await res.json()
      setNotice('Simulated payment: '+receipt.status+'. Your trip updates after processing.')
      refreshPayments(v=>v+1)
    } catch(e){setNotice(String(e))} finally {setPaying('')}
  }
  const [rows,setRows]=useState<Trip[]>([]),[error,setError]=useState('')
  async function cancel(trip:Trip){
    setPaying(trip.id)
    try{
      const res=await fetch('/api/bookings/'+trip.id+'/cancel',{method:'POST',headers:{Authorization:'Bearer '+session.jwt}})
      if(!res.ok)throw Error('Unable to cancel hold ('+res.status+'). Check the current trip status.')
      sessionStorage.removeItem('airline.hold.'+session.user.email+'.'+trip.flightId)
      const updated:Trip=await res.json()
      setRows(rows=>rows.map(r=>r.id===updated.id?updated:r))
      setNotice(updated.state==='CANCEL_PENDING'?'Cancellation requested. Waiting for seat release.':'Trip status: '+updated.state)
    }catch(e){setNotice(String(e))}finally{setPaying('');refreshPayments(v=>v+1)}
  }
  async function downloadTicket(id:string){
    try{
      const res=await fetch('/api/bookings/'+id+'/ticket',{headers:{Authorization:'Bearer '+session.jwt}})
      if(!res.ok)throw Error('Unable to download ticket ('+res.status+').')
      const url=URL.createObjectURL(await res.blob())
      const link=document.createElement('a')
      link.href=url
      link.download='ticket-'+id+'.txt'
      link.click()
      setTimeout(()=>URL.revokeObjectURL(url),1000)
    }catch(e){setNotice(String(e))}
  }
  useEffect(()=>{
    const abort=new AbortController()
    async function refresh(){
      try{
        const res=await fetch('/api/bookings',{headers:{Authorization:'Bearer '+session.jwt},signal:abort.signal})
        if(!res.ok)throw Error('Unable to load trips ('+res.status+').')
        setRows(await res.json());setError('')
      }catch(e){if(!abort.signal.aborted)setError(String(e))}
    }
    void refresh();const timer=setInterval(refresh,5000)
    return ()=>{abort.abort();clearInterval(timer)}
  },[session.jwt,revision,paymentRevision])
  return <div><h2>My trips</h2>{error&&<p role="alert">{error}</p>}
    <p role="status">{notice}</p>{!error&&!rows.length&&<p>No reservations yet.</p>}
    {rows.map(r=><article key={r.id}><div><b>{r.flightNumber} · {r.state}</b><small>{r.departure} · USD {r.fareUsd}</small>
    <small>Reservation {r.id}</small>{r.state==='CONFIRMED'&&<button onClick={()=>downloadTicket(r.id)}>Download e-ticket</button>}
    {r.state==='HELD'&&<><small>Held until {new Date(r.expiresAt).toLocaleString()}</small>
    <button disabled={!!paying} onClick={()=>cancel(r)}>Cancel hold</button>
    <button disabled={!!paying||!mode} onClick={()=>pay(r.id)}>{mode==='razorpay-test'?'Pay with Razorpay (test)':mode==='simulated'?'Simulate payment':'Checkout unavailable'}</button></>}</div></article>)}</div>
}
