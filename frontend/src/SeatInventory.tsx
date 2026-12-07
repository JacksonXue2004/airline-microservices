import {useState} from 'react'

type Seats={capacity:number,held:number,sold:number,available:number}

export function SeatInventory({id,token}:{id:number,token:string}){
  const [seats,setSeats]=useState<Seats|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState('')
  async function load(){
    setBusy(true);setError('')
    try{
      const res=await fetch('/api/flight-instances/'+id+'/inventory',{headers:{Authorization:'Bearer '+token},cache:'no-store'})
      if(!res.ok)throw Error('Seat inventory unavailable. Try again.')
      setSeats(await res.json())
    }catch(e){setSeats(null);setError(String(e))}finally{setBusy(false)}
  }
  return <div><button type="button" disabled={busy} onClick={load}>{busy?'Loading seats...':seats?'Refresh inventory':'View inventory'}</button>
    <small role="status">{error || (seats && [seats.capacity+' total',seats.held+' held',seats.sold+' sold',seats.available+' available'].join(' / '))}</small></div>
}
