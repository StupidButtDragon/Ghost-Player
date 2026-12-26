#!/usr/bin/env python3
"""A pretend Xtream provider for testing the Windows app: python3 provider.py [port]. Login test / pass. Its channels loop sample.ts,
its films are sample.mp4 (both made by make_samples.sh)."""
import datetime, http.server, json, os, re, sys, time, urllib.parse
HERE = os.path.dirname(os.path.abspath(__file__))
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
CATS = ["News", "Sports", "Films", "Kids"]
NAMES = ["Harbour News HD", "Morning Desk", "World Report", "City 24", "Weather Now", "Business Hour", "Goal Zone HD", "Court Side", "Pit Lane", "Ring Side", "Outdoor Life", "Snow Sports",
         "Classic Cinema", "Night Movies 4K", "Family Films", "Western Trail", "Comedy House", "Drama One", "Cartoon Bay", "Little Learners", "Story Time", "Robot Club", "Animal Pals", "Craft Corner"]
FILMS = [("Lantern Bay (2024)", 2024), ("4K-NF - Lantern Bay (2024)", 2024), ("Lantern Bay (2024) 4K DV", 2024), ("Paper Kingdom", 2023), ("The Long Tide", 2022), ("Copper Sky", 2021),
         ("Midnight Orchard", 2025), ("Seven Bridges", 2020), ("Quiet Engines", 2019), ("Glass Harbour", 2024), ("Northbound", 2023)]
SHOWS = ["Harbour Lights", "The Night Shift", "Island Kitchen"]

class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"
    def log_message(self, *a): pass
    def send(self, body, kind="application/json"):
        body = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(200); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = dict(urllib.parse.parse_qsl(u.query))
        try:
            if u.path == "/player_api.php": self.send(self.api(q))
            elif u.path == "/xmltv.php": self.send(self.guide(), "application/xml")
            elif u.path.startswith("/live/test/pass/"): self.live()
            elif u.path.startswith("/timeshift/test/pass/"): self.past(u.path)
            elif u.path.startswith("/scores/"): self.scores(u.path, q)
            elif re.match(r"/(movie|series)/test/pass/", u.path): self.file("sample.mp4")
            else: self.send_error(404)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError): pass
    def api(self, q):
        if q.get("username") != "test" or q.get("password") != "pass": return {"user_info": {"auth": 0}}
        a = q.get("action")
        cats = [{"category_id": str(i + 1), "category_name": c} for i, c in enumerate(CATS)]
        if a is None: return {"user_info": {"auth": 1, "status": "Active", "max_connections": "3"}, "server_info": {"timezone": "UTC"}}
        if a == "get_live_categories": return cats
        if a == "get_vod_categories": return [{"category_id": "1", "category_name": "New films"}, {"category_id": "2", "category_name": "Drama"}]
        if a == "get_series_categories": return [{"category_id": "1", "category_name": "Drama"}]
        if a == "get_live_streams":
            return [{"num": i + 1, "name": n, "stream_id": 100 + i, "category_id": str(i // 6 + 1), "epg_channel_id": f"ch{i}" if i % 5 else None, "stream_icon": "", "tv_archive": 1 if i < 12 else 0, "tv_archive_duration": 3} for i, n in enumerate(NAMES)]
        if a == "get_vod_streams": return [{"name": n, "stream_id": 500 + i, "category_id": "1" if i < 6 else "2", "container_extension": "mp4", "year": str(y), "rating": "7.4"} for i, (n, y) in enumerate(FILMS)]
        if a == "get_series": return [{"name": n, "series_id": 900 + i, "category_id": "1", "releaseDate": "2024-03-01"} for i, n in enumerate(SHOWS)]
        if a == "get_vod_info": return {"info": {"plot": "Two lighthouse keepers find a message that was never meant to arrive.", "genre": "Mystery", "duration_secs": 90, "cast": "A. Marlow, J. Finch", "director": "R. Vale"}, "movie_data": {"stream_id": q["vod_id"], "container_extension": "mp4"}}
        if a == "get_series_info":
            return {"info": {"name": SHOWS[int(q["series_id"]) - 900], "plot": "Life and secrets in a small harbour town.", "genre": "Drama"},
                    "episodes": {str(s): [{"id": f"{q['series_id']}{s}{e}", "episode_num": e, "title": t, "container_extension": "mp4", "info": {"plot": "Something washes ashore.", "duration_secs": 90}} for e, t in enumerate(["Landfall", "Undertow", "The Keeper", "Low Water"], 1)] for s in (1, 2)}}
        return []
    def guide(self):
        o = ['<?xml version="1.0" encoding="UTF-8"?><tv>']; t0 = datetime.datetime.now(datetime.timezone.utc).replace(minute=0, second=0, microsecond=0) - datetime.timedelta(hours=30)
        for i, n in enumerate(NAMES): o.append(f'<channel id="ch{i}"><display-name>{n.replace(" HD", "")}</display-name></channel>')
        shows = ["Headlines", "The Big Interview", "Match Night", "Tales & Trails", "Late Review", "Around the Bay", "Open House"]
        f = "%Y%m%d%H%M%S +0000"
        for i in range(len(NAMES)):
            t = t0; k = i
            while t < t0 + datetime.timedelta(hours=60):
                e = t + datetime.timedelta(minutes=[30, 60, 90, 45][k % 4]); s = "Live Football: Harbour City v Northbridge United" if i == 6 and t <= datetime.datetime.now(datetime.timezone.utc) < e else shows[k % len(shows)].replace("&", "&amp;")
                o.append(f'<programme start="{t.strftime(f)}" stop="{e.strftime(f)}" channel="ch{i}"><title>{s}</title><desc>What is happening on {NAMES[i]}, with guests and pictures from around the country.</desc></programme>'); t = e; k += 1
        return ("".join(o) + "</tv>").encode()
    def past(self, path):
        """Catch-up: /timeshift/user/pass/minutes/2026-01-31:20-30/id.ts, sent at once: 20 seconds for a minute, so tests end soon."""
        minutes = min(int(path.split("/")[4]), 6); open(os.path.join(HERE, "past.log"), "a").write(path + "\n")
        data = open(os.path.join(HERE, "sample.ts"), "rb").read(); self.send_response(200); self.send_header("Content-Type", "video/mp2t"); self.end_headers()
        for _ in range(minutes): self.wfile.write(data)
    def scores(self, path, q):
        """ESPN's answers for one football competition: a game on now and one to come."""
        if "/eng.1/scoreboard" in path:
            now = datetime.datetime.now(datetime.timezone.utc); f = "%Y-%m-%dT%H:%MZ"
            def side(i, n, ha, s): return {"id": str(i), "homeAway": ha, "score": s, "team": {"id": str(i), "displayName": n, "shortDisplayName": n, "abbreviation": n[:3].upper()}}
            def game(i, at, state, detail, a, b, s): return {"id": str(i), "date": at.strftime(f), "competitions": [{"id": str(i), "date": at.strftime(f), "competitors": [side(i * 10, a, "home", s[0]), side(i * 10 + 1, b, "away", s[1])],
                "status": {"displayClock": detail, "type": {"state": state, "shortDetail": detail, "detail": detail}}}], "status": {"displayClock": detail, "type": {"state": state, "shortDetail": detail, "detail": detail}}}
            day = q.get("dates", "") == now.strftime("%Y%m%d")
            return self.send({"leagues": [{"name": "English Premier League"}], "events": [game(1, now - datetime.timedelta(minutes=20), "in", "20'", "Harbour City", "Northbridge United", ("1", "0")),
                game(2, now + datetime.timedelta(minutes=1), "pre", "", "Eastport", "Westmere Rovers", ("0", "0"))] if day else []})
        if "/summary" in path: return self.send({"rosters": [], "boxscore": {"teams": []}, "keyEvents": [{"type": {"type": "goal"}, "clock": {"displayValue": "12'"}, "team": {"id": "10"}, "participants": [{"athlete": {"displayName": "J. Finch"}}]}]})
        self.send({})
    def live(self):
        data = open(os.path.join(HERE, "sample.ts"), "rb").read(); self.send_response(200); self.send_header("Content-Type", "video/mp2t"); self.end_headers()
        end = time.time() + 120; rate = len(data) / 20.0; sent = 0; start = time.time() - 4  # 20 seconds long; 4 ahead
        while time.time() < end:
            if sent > (time.time() - start) * rate: time.sleep(.05); continue
            i = sent % len(data); self.wfile.write(data[i:i + 18800]); sent += len(data[i:i + 18800])
    def file(self, name):
        p = os.path.join(HERE, name); n = os.path.getsize(p); a, b = 0, n - 1
        m = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        if m: a = int(m[1]); b = int(m[2] or n - 1)
        self.send_response(206 if m else 200); self.send_header("Content-Type", "video/mp4"); self.send_header("Accept-Ranges", "bytes"); self.send_header("Content-Length", str(b - a + 1))
        if m: self.send_header("Content-Range", f"bytes {a}-{b}/{n}")
        self.end_headers()
        with open(p, "rb") as f: f.seek(a); self.wfile.write(f.read(b - a + 1))

http.server.ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
