import {useEffect,useState,type FormEvent} from 'react'

import {SeatInventory} from './SeatInventory'

type Departure={id:number,flightNumber:string,departureDateTime:string,fareUsd:number|null,
  departureAirport:{iataCode:string},arrivalAirport:{iataCode:string}}

export function DepartureFares({token,revision}:{token:string,revision:number}){
  const [page,setPage]=useState(0),[pages,setPages]=useState(0),[rows,setRows]=useState<Departure[]>([])
  const [refresh,setRefresh]=useState(0),[message,setMessage]=useState(''),[saving,setSaving]=useState(false)
  useEffect(()=>{
    const abort=new AbortController()
    async function load(){
      setRows([])
      try{
        const res=await fetch('/api/flight-instances?size=10&sort=id,desc&page='+page,
          {headers:{Authorization:'Bearer '+token},signal:abort.signal})
        if(!res.ok)throw Error('Unable to load departures ('+res.status+').')
        const result=await res.json()
        if(!abort.signal.aborted){setRows(result.content);setPages(result.totalPages)}
      }catch(e){if(!abort.signal.aborted)setMessage(String(e))}
    }
    void load()
    return ()=>abort.abort()
  },[page,token,revision,refresh])
  async function save(e:FormEvent<HTMLFormElement>,row:Departure){
    e.preventDefault()
    const fare=Number(new FormData(e.currentTarget).get('fare'))
    setSaving(true)
    try{
      const res=await fetch('/api/flight-instances/'+row.id+'/fare',{method:'PATCH',
        headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},
        body:JSON.stringify({expectedFareUsd:row.fareUsd,fareUsd:fare})})
      if(res.status===409)setMessage('The fare changed while you were editing. Review the refreshed price.')
      else if(!res.ok)throw Error('Unable to save fare ('+res.status+').')
      else setMessage('Fare updated for '+row.flightNumber+'.')
      setRefresh(v=>v+1)
    }catch(err){setMessage(String(err))}finally{setSaving(false)}
  }
  return <section><h2>Departure fares and inventory</h2><p role="status">{message}</p>
    {rows.map(row=><article key={row.id}><div><b>{row.flightNumber} · {row.departureAirport.iataCode} — {row.arrivalAirport.iataCode}</b>
      <small>{row.departureDateTime.replace('T',' ')}</small></div>
      <form onSubmit={e=>save(e,row)}><label>Fare · USD<input name="fare" type="number" min=".01" max="99999999.99"
        step=".01" defaultValue={row.fareUsd??''} required/></label><button disabled={saving}>Save fare</button></form><SeatInventory id={row.id} token={token}/></article>)}
    {pages>1&&<footer><button disabled={saving||page===0} onClick={()=>setPage(page-1)}>Previous</button>
    {page+1} / {pages}<button disabled={saving||page+1>=pages} onClick={()=>setPage(page+1)}>Next</button></footer>}</section>
}
