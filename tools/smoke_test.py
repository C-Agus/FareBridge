#!/usr/bin/env python3
"""Start the whole stack with Docker and check it end to end (FND-01, NET-06, PLN-01, PLN-02, PLN-03).

Usage:
    python tools/smoke_test.py

What the page displays is covered by the client's own tests. Needs Docker and Python 3.9+, nothing else. It runs as a separate Compose project on its own
ports and removes everything it created, so it never touches your development stack or its data.
"""
from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WEB = "http://127.0.0.1:13000"
# The empty value overrides a local .env, so that docker-compose.yml's own defaults are tested.
ENV = {**os.environ, "WEB_PORT": "13000", "API_PORT": "18080", "DB_PORT": "15432", "LOAD_DEMO_NETWORK": ""}
DEMO_OPERATORS = ["Lantern Van", "Pebble Shuttle", "Willowbend Bus"]


def compose(*args: str, check: bool = True) -> None:
    subprocess.run(["docker", "compose", "-p", "farebridge-smoke", *args], cwd=ROOT, env=ENV, check=check)


def docker_problem() -> str | None:
    """Why Docker can't be used on this machine, or None if it can."""
    if shutil.which("docker") is None:
        return "Docker is not installed, or not on the PATH. See https://docs.docker.com/get-started/get-docker/"
    for command, meaning in (
        (["docker", "compose", "version"], "The Docker Compose plugin is missing"),
        (["docker", "info"], "Docker is installed, but it isn't running or you don't have permission to use it"),
    ):
        result = subprocess.run(command, capture_output=True, text=True)
        if result.returncode != 0:
            return f"{meaning}:\n{result.stderr.strip()}"
    return None


def get(path: str) -> tuple[int, str]:
    """HTTP status and body; status 0 if nothing answered."""
    try:
        with urllib.request.urlopen(WEB + path, timeout=10) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()
    except OSError as e:
        return 0, str(e)


def is_up(answer: tuple[int, str]) -> bool:
    try:
        return answer[0] == 200 and json.loads(answer[1]).get("status") == "UP"
    except ValueError:  # e.g. an HTML page instead of the API's JSON
        return False


def is_home_page(answer: tuple[int, str]) -> bool:
    """The page itself, and the script that renders it. nginx answers unknown paths with the page."""
    script = re.search(r'<script[^>]* src="([^"]+)"', answer[1])
    if answer[0] != 200 or script is None:
        return False
    status, body = get(script.group(1))
    return status == 200 and "<html" not in body[:200]


def suggests_library_and_clinic(answer: tuple[int, str]) -> bool:
    """With their time zones, from which the web client works out what time it is there."""
    return answer[0] == 200 and [(s["name"], s["timeZone"]) for s in json.loads(answer[1])["stops"]] == [
        ("Library", "America/New_York"), ("Clinic", "America/New_York")]


def stop_id(name: str) -> int:
    """The ID that the web client gets when a rider picks this stop."""
    status, body = get(f"/api/stops?name={name}")
    ids = [s["id"] for s in json.loads(body)["stops"] if s["name"] == name] if status == 200 else []
    if len(ids) != 1:
        raise AssertionError(f"PLN-02: expected one stop named {name}, but got {status} {body}")
    return ids[0]


def finds_the_buses_to_campus(answer: tuple[int, str]) -> bool:
    """Six buses, the 9:05 first, with the fare as whole cents."""
    if answer[0] != 200:
        return False
    result = json.loads(answer[1])
    itineraries = result["itineraries"]
    return (result["window"] == {"from": "2027-01-04T09:00:00-05:00", "until": "2027-01-04T12:00:00-05:00"}
            and len(itineraries) == 6 and itineraries[0]["legs"][0]["departure"] == "2027-01-04T09:05:00-05:00"
            and itineraries[0]["legs"][0]["arrival"] == "2027-01-04T09:32:00-05:00"
            and itineraries[0]["total"] == {"cents": 200, "currency": "USD"})


def expect(what: str, path: str, ok, seconds: int) -> None:
    deadline = time.monotonic() + seconds
    while not ok(answer := get(path)):
        if time.monotonic() > deadline:
            raise AssertionError(f"{what}: gave up after {seconds} s, last answer from {path}: {answer}")
        time.sleep(1)
    print(f"PASS  {what}", flush=True)


def expect_demo_operators(seconds: int) -> None:
    """Asks the database, because no endpoint lists operators. The API loads them just after it starts."""
    query = ["exec", "-T", "db", "psql", "-U", "farebridge", "-d", "farebridge", "-At",
             "-c", "SELECT name FROM operators ORDER BY name"]
    deadline = time.monotonic() + seconds
    while True:
        result = subprocess.run(["docker", "compose", "-p", "farebridge-smoke", *query], cwd=ROOT, env=ENV,
                                capture_output=True, text=True)
        if result.returncode == 0 and result.stdout.splitlines() == DEMO_OPERATORS:
            print("PASS  NET-06    the database contains the demo operators", flush=True)
            return
        if time.monotonic() > deadline:
            raise AssertionError(f"NET-06: expected the operators {DEMO_OPERATORS}, but gave up after {seconds} s. "
                                 f"Last answer: {result.stdout}{result.stderr}")
        time.sleep(1)


def main() -> int:
    if problem := docker_problem():
        print(f"Nothing was tested. {problem}", file=sys.stderr)
        return 1
    try:
        # An interrupted run leaves its database behind, already seeded.
        compose("down", "--volumes")
        compose("up", "--build", "--detach")
        expect("FND-01.1  database, API and web client start with one command", "/api/health", is_up, 120)
        expect("FND-01.2  the home page and its script are served", "/", is_home_page, 10)
        expect_demo_operators(30)
        # The requests that the web client makes for the search in the README, in the same order.
        expect("PLN-02    the demo stops are suggested, with their time zones", "/api/stops?name=li", suggests_library_and_clinic, 10)
        search = f"/api/itineraries?from={stop_id('Home')}&to={stop_id('Campus')}&date=2027-01-04&time=09:00"
        expect("PLN-03    a search from Home to Campus finds the buses", search, finds_the_buses_to_campus, 10)
        compose("stop", "api")
        expect("FND-01.3  with the API stopped, health answers 502", "/api/health", lambda a: a[0] == 502, 30)
        expect("FND-01.3  with the API stopped, the home page still loads", "/", is_home_page, 10)
        compose("restart", "web")
        expect("FND-01.3  the web client also starts while the API is stopped", "/", is_home_page, 30)
        compose("start", "api")
        expect("FND-01    the web client finds the API again", "/api/health", is_up, 120)
    except (AssertionError, subprocess.CalledProcessError) as e:
        print(f"FAIL  {e}", file=sys.stderr)
        compose("ps", "--all", check=False)
        compose("logs", "--tail", "60", check=False)
        return 1
    finally:
        compose("down", "--volumes", "--rmi", "local", check=False)
    print("OK: all smoke checks passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
