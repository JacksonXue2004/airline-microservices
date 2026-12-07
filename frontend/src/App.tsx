import {useEffect,useState, type FormEvent} from 'react'
import {createRoot} from 'react-dom/client'
import './style.css'
import {Account,readSession,type Session} from './Account'
import {Fleet} from './Fleet'
import {DepartureFares} from './DepartureFares'
import {Reserve,Trips} from './Reservations'

type Flight = {id:number,flightNumber:string}
type Listing = Flight & {departureAirport:{iataCode:string},arrivalAirport:{iataCode:string},aircraftModel:string,
  departureDateTime:string,arrivalDateTime:string,availableSeats:number,fareUsd:number}
const day='2027-05-15'
async function api<T>(path:string, options?:RequestInit):Promise<T>{
  const res=await fetch('/api/'+path,options)
  if(!res.ok) throw new Error('Request failed ('+res.status+'). Please check service availability.')
  return res.json()
}
function Passenger({session,onChanged}:{session:Session|null,onChanged:()=>void}){
  const [origin,setOrigin]=useState('SFO'),[dest,setDest]=useState('JFK'),[date,setDate]=useState(day)
  const [rows,setRows]=useState<Listing[]>([]),[notice,setNotice]=useState(''),[busy,setBusy]=useState(false)
  const [page,setPage]=useState(0),[pages,setPages]=useState(0)
  async function search(n:number){
    setBusy(true);setNotice('');setPages(0);setRows([])
    try {
      const params=new URLSearchParams({origin,destination:dest,date,page:String(n),size:'10'})
      const result=await api<{content:Listing[],totalPages:number}>('flight-instances/search?'+params)
      setRows(result.content);setPages(result.totalPages);setPage(n)
      if(!result.content.length)setNotice('No flights found for this route and departure date.')
    } catch(e){setNotice(String(e))} finally {setBusy(false)}
  }
  useEffect(()=>{void search(0)},[])
  return <><h1>Find a flight</h1><form onSubmit={e=>{e.preventDefault();void search(0)}}>
    <label>From <input required maxLength={3} pattern="[A-Z]{3}" value={origin} onChange={e=>setOrigin(e.target.value.toUpperCase())}/></label>
    <label>To <input required maxLength={3} pattern="[A-Z]{3}" value={dest} onChange={e=>setDest(e.target.value.toUpperCase())}/></label>
    <label>Departure date<input type="date" required value={date} onChange={e=>setDate(e.target.value)}/></label>
    <button disabled={busy}>{busy?'Searching…':'Search flights'}</button></form>
    <h2>Departures</h2><p role="status">{notice}</p>
    {rows.map(r=><article key={r.id}><div><small>{r.flightNumber} · {r.aircraftModel}</small><h3>{r.departureAirport.iataCode} — {r.arrivalAirport.iataCode}</h3>
    <span>{r.departureDateTime.replace('T',' ').slice(0,16)} to {r.arrivalDateTime.replace('T',' ').slice(0,16)} · Local times</span></div>
    <aside><b>{new Intl.NumberFormat('en-US',{style:'currency',currency:'USD'}).format(r.fareUsd)}</b><small>{r.availableSeats} seats at publication</small>
    <Reserve flightId={r.id} session={session} onChanged={onChanged}/></aside></article>)}
    {pages>1&&<footer><button disabled={busy||page===0} onClick={()=>search(page-1)}>Previous</button> {page+1} / {pages} <button disabled={busy||page+1>=pages} onClick={()=>search(page+1)}>Next</button></footer>}</>
}
function Admin({token}:{token:string}){
  const [revision,setRevision]=useState(0)
  const [flights,setFlights]=useState<Flight[]>([]),[notice,setNotice]=useState(''),[busy,setBusy]=useState(false)
  useEffect(()=>{api<{content:Flight[]}>('flights/airline?size=100',{headers:{Authorization:'Bearer '+token}})
    .then(r=>setFlights(r.content)).catch(e=>setNotice(String(e)))},[token])
  async function publish(e:FormEvent<HTMLFormElement>){
    e.preventDefault();const data=new FormData(e.currentTarget);setBusy(true);setNotice('')
    try{
      const row=await api<Listing>('flight-instances',{method:'POST',headers:{'Content-Type':'application/json',Authorization:'Bearer '+token},
        body:JSON.stringify({flightId:Number(data.get('flight')),departureDateTime:data.get('departure'),
          arrivalDateTime:data.get('arrival'),fareUsd:Number(data.get('fare'))})})
      setRevision(v=>v+1)
      setNotice('Published '+row.flightNumber+' · '+row.departureDateTime.slice(0,10)+' · '+row.availableSeats+' seats.')
    } catch(e){setNotice(String(e))} finally {setBusy(false)}
  }
  return <><h1>Publish a departure</h1><p>Schedule a flight from your fleet. Times are local to each airport.</p>
    <form onSubmit={publish}><label>Flight<select name="flight" required>{flights.map(f=><option key={f.id} value={f.id}>{f.flightNumber}</option>)}</select></label>
    <label>Departs<input type="datetime-local" name="departure" required defaultValue={day+'T23:30'}/></label>
    <label>Arrives<input type="datetime-local" name="arrival" required defaultValue="2027-05-16T07:30"/></label>
    <label>Fare · USD<input type="number" name="fare" required min=".01" step=".01" defaultValue="200"/></label>
    <button disabled={busy||!flights.length}>{busy?'Publishing…':'Publish flight'}</button></form><p role="status">{notice}</p><DepartureFares token={token} revision={revision}/><Fleet key={token} token={token}/></>
}
const admin=location.pathname==='/admin'
function Portal(){
  const [revision,setRevision]=useState(0)
  const [session,setSession]=useState<Session|null>(readSession)
  function change(next:Session|null){
    if(next)sessionStorage.setItem('airline.session',JSON.stringify(next))
    else sessionStorage.removeItem('airline.session')
    setSession(next)
  }
  return <><header><strong>Airline / Flight desk</strong><nav><a href="/">Passenger</a><a href="/admin">Operations</a></nav></header>
    <section>{!admin&&<Passenger session={session} onChanged={()=>setRevision(v=>v+1)}/>}<Account session={session} change={change}/>
    {!admin&&session?.user.role==='ROLE_USER'&&<Trips key={session.user.email} session={session} revision={revision}/>}
    {admin&&(session?.user.role==='ROLE_AIRLINE_OWNER'?<Admin token={session.jwt}/>:<p>Sign in with an airline owner account to publish departures.</p>)}</section></>
}
createRoot(document.getElementById('root')!).render(<Portal/>)
