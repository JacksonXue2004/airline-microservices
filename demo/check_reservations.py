"""Requires seeded phase 1 and the phase 3 overlay. Uses fresh accounts and a test departure."""
import json
import uuid
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from check_access import BASE, principal, call

def reserve(token, flight_id, key):
    req=Request(BASE+"/api/bookings",json.dumps({"flightId":flight_id}).encode(),
                {"Content-Type":"application/json","Authorization":"Bearer "+token,"Idempotency-Key":key})
    try:
        with urlopen(req,timeout=20) as response:
            return response.status,json.load(response)
    except HTTPError as error:
        return error.code,None

def main():
    owner=principal(1)
    flight=call("GET","/api/flights/airline",200,token=owner)["content"][0]["id"]
    row=call("POST","/api/flight-instances",201,{"flightId":flight,"fareUsd":197,
        "departureDateTime":"2027-08-14T23:00:00","arrivalDateTime":"2027-08-15T07:00:00"},owner)
    flight_id=row["id"]
    capacity=row["availableSeats"]
    left,right,setup=[principal() for _ in range(3)]
    assert call("GET","/api/bookings",200,token=left)==[]
    for _ in range(capacity-1):
        assert reserve(setup,flight_id,str(uuid.uuid4()))[0]==200
    barrier=Barrier(2)
    def race(token):
        key=str(uuid.uuid4())
        barrier.wait()
        status,trip=reserve(token,flight_id,key)
        return status,trip,key,token
    with ThreadPoolExecutor(max_workers=2) as pool:
        results=list(pool.map(race,[left,right]))
    assert sorted(r[0] for r in results)==[200,409],[(r[0]) for r in results]
    _,trip,key,winner=next(r for r in results if r[0]==200)
    assert trip["state"]=="HELD" and trip["fareUsd"]==197
    status,retry=reserve(winner,flight_id,key)
    assert status==200 and retry["id"]==trip["id"]
    assert len(call("GET","/api/bookings",200,token=winner))==1
    other=right if winner==left else left
    call("GET","/api/bookings/"+trip["id"],404,token=other)
    print(f"PASS flight={flight_id}, capacity={capacity}, last-seat results=200/409, retry same reservation, foreign GET 404.")
if __name__=="__main__":
    main()
