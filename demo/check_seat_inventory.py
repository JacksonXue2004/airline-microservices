"""Live seat counts through the local owner gateway; uses a disposable departure."""
from uuid import uuid4
from check_access import call, principal
from check_payments import wait_trip, sql
from check_reservations import reserve

def main():
    owner,other,passenger=principal(1),principal(2),principal()
    assert call("GET","/api/payments/mode",200,token=passenger)["mode"]=="simulated"
    flight=call("GET","/api/flights/airline",200,token=owner)["content"][0]["id"]
    departure=call("POST","/api/flight-instances",201,dict(flightId=flight,fareUsd=170,
        departureDateTime="2027-12-15T09:00:00",arrivalDateTime="2027-12-15T17:00:00"),owner)
    ident=departure["id"]
    path=f"/api/flight-instances/{ident}/inventory"
    capacity=departure["availableSeats"]
    def counts(held,sold):
        assert call("GET",path,200,token=owner)==dict(capacity=capacity,held=held,sold=sold,available=capacity-held-sold)
    def hold():
        status,trip=reserve(passenger,ident,str(uuid4()))
        assert status==200,status
        return trip["id"]
    call("GET",path,404,token=other)
    call("GET",path,403,token=passenger)
    counts(0,0)
    first=hold()
    second=hold()
    counts(2,0)
    call("POST",f"/api/bookings/{first}/cancel",200,token=passenger)
    counts(1,0)
    call("POST",f"/api/payments/{second}?outcome=SUCCESS",200,token=passenger)
    wait_trip(passenger,second,"CONFIRMED")
    counts(0,1)
    third=hold()
    counts(1,1)
    for booking in (second,third):
        sql("inventory",f"UPDATE seat_hold SET expires_at=CURRENT_TIMESTAMP-INTERVAL 1 SECOND WHERE booking_id='{booking}'")
    counts(0,1)
    print("PASS: scoped inventory before booking, active holds, cancellation, sale, expired hold and retained sold seat.")

if __name__=="__main__":
    main()

