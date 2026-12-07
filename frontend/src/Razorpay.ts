type Order = {key:string,orderId:string,amount:number,currency:string}
type Options = {key:string,order_id:string,amount:number,currency:string,name:string,
  handler:()=>void,modal:{ondismiss:()=>void}}
declare global {
  interface Window { Razorpay?:new (options:Options)=>{open:()=>void} }
}

async function loadCheckout(){
  if(window.Razorpay)return window.Razorpay
  await new Promise<void>((resolve,reject)=>{
    const script=document.createElement('script')
    script.src='https://checkout.razorpay.com/v1/checkout.js'
    script.onload=()=>resolve()
    script.onerror=()=>{script.remove();reject(Error('Unable to load Razorpay Checkout.'))}
    document.head.appendChild(script)
  })
  if(!window.Razorpay)throw Error('Razorpay Checkout unavailable.')
  return window.Razorpay
}

export async function openCheckout(id:string,jwt:string){
  const Checkout=await loadCheckout()
  const res=await fetch('/api/payments/'+id+'/checkout',{method:'POST',headers:{Authorization:'Bearer '+jwt}})
  if(!res.ok)throw Error('Unable to open payment ('+res.status+').')
  const order:Order=await res.json()
  return new Promise<string>((resolve)=>{
    new Checkout({key:order.key,order_id:order.orderId,amount:order.amount,currency:order.currency,
      name:'Airline booking',handler:()=>resolve('Payment submitted. Waiting for confirmation.'),
      modal:{ondismiss:()=>resolve('Checkout closed. Your trip status will refresh.')}}).open()
  })
}
