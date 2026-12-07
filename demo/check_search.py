"""Read-only HTTP acceptance checks against the isolated demo (including during catalog outages)."""
from urllib.request import urlopen
import json

for date, number, model, seats, fare in [(15,"SF101","E190",90,214),(16,"SF102","A320",150,215)]:
    url = f"http://127.0.0.1:15005/api/flight-instances/search?origin=SFO&destination=JFK&date=2027-05-{date}"
    with urlopen(url, timeout=10) as res:
        rows = json.load(res)["content"]
    assert rows and all(row["departureDateTime"].startswith(f"2027-05-{date}") for row in rows)
    assert any(row["flightNumber"] == number and row["aircraftModel"] == model and row["availableSeats"] == seats
               and row["fareUsd"] == fare and row["arrivalDateTime"].startswith(f"2027-05-{date+1}")
               for row in rows), rows
with urlopen("http://127.0.0.1:15005/api/flight-instances/search?origin=JFK&destination=SFO&date=2027-05-15") as res:
    assert json.load(res)["content"] == []
print("PASS: departure dates, overnight arrivals, aircraft, capacities, fares and empty route.")
