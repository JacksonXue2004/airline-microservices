"""Seed a fresh isolated phase-one Compose database via its public APIs."""
import json
from urllib.request import Request, urlopen
from urllib.error import HTTPError

def post(port, path, body, headers=None):
    req = Request(f"http://127.0.0.1:{port}/api/{path}", json.dumps(body).encode(),
                  {"Content-Type":"application/json", **(headers or {})})
    try:
        with urlopen(req, timeout=10) as response:
            return json.load(response)
    except HTTPError as exc:
        raise RuntimeError(f"{path} failed ({exc.code}): {exc.read().decode()}") from exc

def main():
    airports = []
    for code, name in [("SFO","San Francisco"),("JFK","New York")]:
        city = post(15004,"cities",dict(name=name,cityCode=code,countryCode="US",countryName="United States",
                                        regionCode="CA" if code=="SFO" else "NY"))
        airport = post(15004,"airports",dict(iataCode=code,name=name,cityId=city["id"]))
        airports.append(airport["id"])
    owner = {"X-User-Id":"1"}
    airline = post(15002,"airlines",dict(iataCode="SF",icaoCode="SFA",name="Pacific Air"),owner)
    for number,seats,model,date in [(101,90,"E190",15),(102,150,"A320",16)]:
        plane = post(15002,"aircrafts",dict(code=f"N{number}",model=model,manufacturer="Demo",
                     seatingCapacity=seats,economySeats=seats-3,businessSeats=1,premiumEconomySeats=1,
                     firstClassSeats=1,status="ACTIVE",isAvailable=True),owner)
        flight = post(15005,"flights",dict(flightNumber=f"SF{number}",aircraftId=plane["id"],
                      departureAirportId=airports[0],arrivalAirportId=airports[1]),{"Airline-Id":str(airline["id"])})
        result = post(15005,"flight-instances",dict(flightId=flight["id"],departureDateTime=f"2027-05-{date}T23:30:00",
                      arrivalDateTime=f"2027-05-{date+1}T07:30:00",fareUsd=199+date),{"X-Airline-Id":str(airline["id"])})
        assert result["availableSeats"] == seats and result["aircraftId"] == plane["id"]
        print(result["flightNumber"],result["departureDateTime"],result["aircraftModel"],result["availableSeats"])
if __name__ == "__main__":
    main()
