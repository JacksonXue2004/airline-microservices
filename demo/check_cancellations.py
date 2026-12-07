"""Passenger cancellations on a disposable one-seat departure in simulated mode."""
from local_stack import container_name
import subprocess
import time
from uuid import uuid4
from check_access import call, principal
from check_reservations import reserve
from check_payments import sql, wait_trip

def container(action, service):
    subprocess.run(["docker",action,container_name(service)],check=True,stdout=subprocess.DEVNULL)

def main():
    owner, a, b = principal(1), principal(), principal()
    assert call("GET","/api/payments/mode",200,token=a)["mode"]=="simulated"
    flight=call("GET","/api/flights/airline",200,token=owner)["content"][0]
    departure=call("POST","/api/flight-instances",201,dict(flightId=flight["id"],fareUsd=199,
        departureDateTime="2027-12-12T09:00:00",arrivalDateTime="2027-12-12T17:00:00"),owner)
    ident=int(departure["id"])
    sql("inventory",f"INSERT INTO stock(flight_id,capacity) VALUES ({ident},1)")
    def book(token):
        key=str(uuid4())
        for _ in range(60):
            status,trip=reserve(token,ident,key)
            if status!=503: break
            time.sleep(1)
        assert status==200,status
        return trip["id"]
    def cancel(token,trip,status=200):
        return call("POST",f"/api/bookings/{trip}/cancel",status,token=token)
    def pay(token,trip):
        return call("POST",f"/api/payments/{trip}?outcome=SUCCESS",200,token=token)
    first=book(a)
    cancel(b,first,404)
    assert reserve(b,ident,str(uuid4()))[0]==409
    assert cancel(a,first)["state"]=="CANCELLED"
    assert cancel(a,first)["state"]=="CANCELLED"
    second=book(b)
    container("stop","kafka")
    try:
        assert pay(b,second)["status"]=="PAID"
        assert cancel(b,second)["state"]=="CANCELLED"
    finally:
        container("start","kafka")
    wait_trip(b,second,"REFUNDED")
    assert pay(b,second)["status"]=="REFUNDED"
    third=book(a)
    container("stop","inventory")
    try:
        assert cancel(a,third,202)["state"]=="CANCEL_PENDING"
    finally:
        container("start","inventory")
    wait_trip(a,third,"CANCELLED")
    fourth=book(b)
    pay(b,fourth)
    wait_trip(b,fourth,"CONFIRMED")
    cancel(b,fourth,409)
    assert reserve(a,ident,str(uuid4()))[0]==409
    print("PASS: ownership, idempotent release, last-seat reuse, late payment refund, recovery after inventory outage, confirmed seat protection.")

if __name__=="__main__":
    main()

