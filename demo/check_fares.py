"""Exercise airline-owned fares through the local gateway with synthetic accounts."""
from uuid import uuid4
from urllib.parse import urlencode
from check_access import call, principal
from check_reservations import reserve

def main():
    owner, other, passenger = principal(1), principal(2), principal()
    flight = call("GET","/api/flights/airline",200,token=owner)["content"][0]
    row = call("POST","/api/flight-instances",201,dict(flightId=flight["id"],fareUsd=129,
               departureDateTime="2027-12-08T23:00:00",arrivalDateTime="2027-12-09T07:00:00"),owner)
    ident = row["id"]
    path = f"/api/flight-instances/{ident}/fare"
    listing = "/api/flight-instances?sort=id,desc"
    assert call("GET",listing,200,token=owner)["content"][0]["id"] == ident
    assert all(item["id"]!=ident for item in call("GET",listing,200,token=other)["content"])
    call("GET",listing,403,token=passenger)
    query=urlencode(dict(origin=row["departureAirport"]["iataCode"],destination=row["arrivalAirport"]["iataCode"],
                         date="2027-12-08",size=50))
    def price():
        page=0
        while True:
            result=call("GET","/api/flight-instances/search?"+query+"&page="+str(page),200)
            for item in result["content"]:
                if item["id"]==ident: return item["fareUsd"]
            if result["last"]: raise AssertionError("Departure missing from search")
            page+=1
    assert price()==129
    def hold():
        status, trip=reserve(passenger,ident,str(uuid4()))
        assert status==200,status
        return trip
    first=hold()
    change={"expectedFareUsd":129,"fareUsd":175.25}
    call("PATCH",path,403,change,passenger)
    call("PATCH",path,404,change,other)
    call("PATCH",path,400,dict(expectedFareUsd=129,fareUsd=-1),owner)
    call("PATCH",path,204,change,owner)
    call("PATCH",path,409,dict(expectedFareUsd=129,fareUsd=180),owner)
    assert price()==175.25
    assert call("GET","/api/bookings/"+first["id"],200,token=passenger)["fareUsd"]==129
    assert hold()["fareUsd"]==175.25
    print("PASS: owner listing, scoped fare update, validation, stale edit, cache invalidation, old and new booking prices.")

if __name__=="__main__":
    main()

