"""Names of containers in the local Compose project under acceptance."""
import os

def container_name(service):
    project = os.environ.get("AIRLINE_CHECK_PROJECT", "airline-phase1")
    return f"{project}-{service}-1"
