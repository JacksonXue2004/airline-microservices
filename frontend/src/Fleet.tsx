import {useEffect,useState,type FormEvent} from 'react'

type Aircraft={id:number,code:string,model:string,manufacturer:string,seatingCapacity:number,totalSeats:number}
const cabins=[['economySeats','Economy'],['premiumEconomySeats','Premium economy'],
  ['businessSeats','Business'],['firstClassSeats','First class']]

export function Fleet({token}:{token:string}){
  const [rows,setRows]=useState<Aircraft[]>([]),[notice,setNotice]=useState(''),[busy,setBusy]=useState(false)
  const [revision,setRevision]=useState(0)
  useEffect(()=>{
    const abort=new AbortController()
    async function load(){
      try{
        const res=await fetch('/api/fleet',{headers:{Authorization:'Bearer '+token},signal:abort.signal})
        if(!res.ok)throw Error('Unable to load fleet ('+res.status+').')
        const fleet=await res.json()
        if(!abort.signal.aborted)setRows(fleet)
      }catch(e){if(!abort.signal.aborted)setNotice(String(e))}
    }
    void load()
    return ()=>abort.abort()
  },[token,revision])
  async function add(e:FormEvent<HTMLFormElement>){
    e.preventDefault()
    const form=e.currentTarget,data=new FormData(form)
    const seats=Object.fromEntries(cabins.map(([name])=>[name,Number(data.get(name))]))
    const total=Object.values(seats).reduce((sum,n)=>sum+n,0)
    const capacity=Number(data.get('seatingCapacity'))
    if(total<1||total>capacity){setNotice('Configure at least one seat and stay within capacity.');return}
    setBusy(true)
    try{
      const res=await fetch('/api/fleet',{method:'POST',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},
        body:JSON.stringify({...Object.fromEntries(data),...seats,seatingCapacity:capacity,status:'ACTIVE',isAvailable:true})})
      if(!res.ok)throw Error(res.status===409?'Aircraft code already registered.':'Unable to register aircraft ('+res.status+').')
      form.reset();setNotice('Aircraft registered.');setRevision(v=>v+1)
    }catch(err){setNotice(String(err))}finally{setBusy(false)}
  }
  return <section><h2>Fleet</h2>{rows.map(row=><article key={row.id}><strong>{row.code} · {row.model}</strong>
    <span>{row.manufacturer} · {row.totalSeats} configured seats / {row.seatingCapacity} capacity</span></article>)}
    <h3>Register aircraft</h3><form onSubmit={add}><label>Aircraft code<input required maxLength={255} name="code"/></label>
    <label>Manufacturer<input required maxLength={50} name="manufacturer"/></label><label>Model<input required maxLength={255} name="model"/></label>
    <label>Seating capacity<input required type="number" min="1" name="seatingCapacity"/></label>
    {cabins.map(([name,label])=><label key={name}>{label} seats<input required type="number" min="0" name={name} defaultValue="0"/></label>)}
    <button disabled={busy}>Register aircraft</button></form><p role="status">{notice}</p></section>
}
