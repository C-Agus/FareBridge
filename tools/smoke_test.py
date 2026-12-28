#!/usr/bin/env python3
"""Start the whole stack with Docker and check it end to end (FND-01, NET-06, PLN-01, PLN-02, PLN-03, ACC-01,
ACC-02, BKG-01, BKG-02, BKG-05, NFR-13).

Usage:
    python tools/smoke_test.py

What the page displays is covered by the client's own tests. Needs Docker and Python 3.9+, nothing else. It runs as a separate Compose project on its own
ports and removes everything it created, so it never touches your development stack or its data.
"""
from __future__ import annotations

import datetime
import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WEB = "http://127.0.0.1:13000"
# The empty value overrides a local .env, so that docker-compose.yml's own defaults are tested.
ENV = {**os.environ, "WEB_PORT": "13000", "API_PORT": "18080", "DB_PORT": "15432", "LOAD_DEMO_NETWORK": "",
       "ALLOW_HTTP": ""}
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


class NoRedirects(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args) -> None:
        return None


class Browser:
    """Sends requests as the web client does: with the cookies, and the XSRF-TOKEN cookie repeated in a header."""

    def __init__(self, over_https: bool = False) -> None:
        # What the proxy of a host adds. The stack itself has no certificate.
        self.proxy_headers = {"X-Forwarded-Proto": "https"} if over_https else {}
        self.cookies: dict[str, str] = {}
        self.set_cookies: list[str] = []
        self.headers: dict[str, str] = {}

    def send(self, method: str, path: str, body: dict | None = None) -> tuple[int, str]:
        """HTTP status and body. Keeps the headers of the reply."""
        headers = {**self.proxy_headers, "Cookie": "; ".join(f"{k}={v}" for k, v in self.cookies.items()),
                   "X-XSRF-TOKEN": self.cookies.get("XSRF-TOKEN", ""), "Content-Type": "application/json"}
        request = urllib.request.Request(WEB + path, method=method, headers=headers,
                                         data=None if body is None else json.dumps(body).encode())
        try:
            reply = urllib.request.build_opener(NoRedirects).open(request, timeout=10)
        except urllib.error.HTTPError as e:
            reply = e
        with reply:
            self.headers = dict(reply.headers)
            self.set_cookies = reply.headers.get_all("Set-Cookie") or []
            for cookie in self.set_cookies:
                name, _, value = cookie.split(";")[0].partition("=")
                self.cookies[name] = value
            return reply.status, reply.read().decode()


def check(what: str, ok: bool, answer: object) -> None:
    if not ok:
        raise AssertionError(f"{what}: got {answer}")
    print(f"PASS  {what}", flush=True)


ACCOUNT = {"name": "Sam", "email": "sam@example.com", "password": "three small boats"}
CREDENTIALS = {"email": ACCOUNT["email"], "password": ACCOUNT["password"]}


def check_accounts() -> None:
    """Over plain HTTP, as on localhost."""
    browser = Browser()
    answer = browser.send("GET", "/api/session")  # As the web client does first. It brings the token.
    check("ACC-02    a new visitor is a guest", answer[0] == 401, answer)
    answer = browser.send("POST", "/api/accounts", ACCOUNT)
    check("ACC-01.3  registering creates a rider", answer[0] == 201 and json.loads(answer[1])["role"] == "RIDER", answer)
    answer = browser.send("DELETE", "/api/session")
    check("ACC-02.3  signing out works", answer[0] == 204, answer)
    answer = browser.send("POST", "/api/session", CREDENTIALS)
    check("NFR-13.4  signing in works on localhost over plain HTTP", answer[0] == 200, answer)
    answer = browser.send("GET", "/api/session")
    check("ACC-02.1  the session is used for the next request", answer[0] == 200, answer)


def next_monday() -> str:
    """At least a week away, so that its buses haven't left in any time zone."""
    today = datetime.date.today()
    return (today + datetime.timedelta(days=14 - today.weekday())).isoformat()


def check_booking() -> None:
    """Books a trip as the web client does, signed in with the account from check_accounts."""
    browser = Browser()
    browser.send("GET", "/api/session")
    browser.send("POST", "/api/session", CREDENTIALS)
    search = f"/api/itineraries?from={stop_id('Home')}&to={stop_id('Campus')}&date={next_monday()}&time=09:00"
    leg = json.loads(get(search)[1])["itineraries"][0]["legs"][0]
    answer = browser.send("GET", f"/api/checkout?ride={leg['ride']}")
    checkout = json.loads(answer[1])
    shares = [share["amount"]["cents"] for share in checkout.get("operatorShares", [])]
    check("BKG-01.2  checkout shows a $2.00 trip, of which the operator gets $1.80 and the platform $0.20",
          answer[0] == 200 and checkout["total"]["cents"] == 200 and shares == [180]
          and checkout["platformFee"]["cents"] == 20, answer)
    payment = {"checkoutId": str(uuid.uuid4()), "rides": [leg["ride"]], "fingerprint": checkout["fingerprint"],
               "paymentMethod": "TEST_CARD_APPROVED"}
    first = browser.send("POST", "/api/bookings", payment)
    check("BKG-02.1  paying books the trip", first[0] == 201, first)
    answer = browser.send("POST", "/api/bookings", payment)
    check("BKG-04.1  paying again gives the same booking", answer == first, answer)
    reference = json.loads(first[1])["reference"]
    answer = browser.send("GET", f"/api/bookings/{reference}")
    ticket = json.loads(answer[1])
    check("BKG-05.1  the ticket shows the trip and the total paid",
          answer[0] == 200 and ticket["reference"] == reference and ticket["total"]["cents"] == 200
          and ticket["legs"][0]["departure"] == leg["departure"], answer)


def check_https_only() -> None:
    """With ALLOW_HTTP off, as everywhere except in local development."""
    plain = Browser()
    answer = plain.send("GET", "/account?a=1")
    check("NFR-13.1  a page over plain HTTP is redirected to HTTPS",
          answer[0] == 301 and plain.headers.get("Location") == "https://127.0.0.1/account?a=1", (answer, plain.headers))
    answer = plain.send("POST", "/api/session", CREDENTIALS)
    check("NFR-13.2  the API refuses plain HTTP", answer[0] == 403 and "HTTPS_REQUIRED" in answer[1], answer)

    secure = Browser(over_https=True)
    answer = secure.send("GET", "/account")
    check("NFR-13    a page over HTTPS is served, and asks for HTTPS from now on",
          answer[0] == 200 and secure.headers.get("Strict-Transport-Security") == "max-age=31536000", (answer, secure.headers))
    secure.send("GET", "/api/session")
    answer = secure.send("POST", "/api/session", CREDENTIALS)
    check("NFR-13.3  signing in over HTTPS gives cookies that only HTTPS gets",
          answer[0] == 200 and any(c.startswith("SESSION=") for c in secure.set_cookies)
          and all("; Secure" in c for c in secure.set_cookies), (answer, secure.set_cookies))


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
        check_accounts()
        check_booking()
        compose("stop", "api")
        expect("FND-01.3  with the API stopped, health answers 502", "/api/health", lambda a: a[0] == 502, 30)
        expect("FND-01.3  with the API stopped, the home page still loads", "/", is_home_page, 10)
        compose("restart", "web")
        expect("FND-01.3  the web client also starts while the API is stopped", "/", is_home_page, 30)
        compose("start", "api")
        expect("FND-01    the web client finds the API again", "/api/health", is_up, 120)
        ENV["ALLOW_HTTP"] = "false"
        compose("up", "--detach")
        expect("NFR-13    the API starts with plain HTTP off", "/api/health", lambda a: "HTTPS_REQUIRED" in a[1], 120)
        check_https_only()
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
