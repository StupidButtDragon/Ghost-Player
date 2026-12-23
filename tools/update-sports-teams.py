#!/usr/bin/env python3
"""Writes app/src/main/assets/sports_teams.txt: the teams of every TheSportsDB league in Espn.kt, from its public league pages
(the shared API key gives only ten teams a league), and college lacrosse's from ESPN's last season. Needs only Python 3 and the network.
Run it when leagues are added, or once a season. --cache DIR keeps the pages between runs."""
import concurrent.futures as cf, html, json, os, re, sys, urllib.parse, urllib.request

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main')
CACHE = sys.argv[sys.argv.index('--cache') + 1] if '--cache' in sys.argv else None
KEYS = dict(FOOTBALL='soccer', AMERICAN_FOOTBALL='football', AUSSIE_RULES='australian-football', RUGBY_LEAGUE='rugby-league', WATER_POLO='water-polo', FIELD_HOCKEY='field-hockey')
BADGES = 'https://r2.thesportsdb.com/images/media/team/badge/'
# The Memorial Cup's page lists no teams: they are the three leagues'.
JOINED = {'hockey/5643': ['hockey/5159', 'hockey/5160', 'hockey/5161']}

def get(url, name):
    path = CACHE and os.path.join(CACHE, name)
    if path and os.path.exists(path) and os.path.getsize(path) > 5000: return open(path, encoding='utf-8', errors='replace').read()
    req = urllib.request.Request(url, headers={'User-Agent': 'GhostCableTV'})
    text = urllib.request.urlopen(req, timeout=60).read().decode('utf-8', 'replace')
    if path: open(path, 'w', encoding='utf-8').write(text)
    return text

def full(shown, slug):
    """The page cuts a name at 15 letters ("Brampton Steelh"); the rest is in its link ("brampton-steelheads")."""
    shown = shown.strip()
    if len(shown) < 14: return shown
    slug = urllib.parse.unquote(slug); i = 0
    for ch in shown.lower():
        if not ch.isalnum(): continue
        while i < len(slug) and not slug[i].isalnum(): i += 1
        if i >= len(slug) or slug[i] != ch: return shown
        i += 1
    return shown + re.sub(r'(?<= )\w', lambda m: m[0].upper(), slug[i:].replace('-', ' '))

def league(key):
    page = get('https://www.thesportsdb.com/league/' + key.split('/')[1], 'L' + key.split('/')[1]); out = {}
    for m in re.finditer(r"<a href='/team/(\d+)-?([^']*)'><img src='([^']*)'[^>]*>(.*?)</a>", page, re.S):
        name = re.sub(r' GAA( Football| Hurling)?$', '', full(html.unescape(re.sub('<[^>]+>', '', m[4])), m[2]))
        badge = m[3].rsplit('/', 1)[0] if m[3].startswith(BADGES) else ''
        if name and not name.startswith('_'): out.setdefault(m[1], (name.replace('|', ' '), badge.removeprefix(BADGES)))
    return key, out

def lacrosse(slug):
    out = {}
    for month in ('02', '03', '04'):
        root = json.loads(get(f'https://site.api.espn.com/apis/site/v2/sports/lacrosse/{slug}/scoreboard?dates=2026{month}&limit=900', f'{slug}{month}.json'))
        for c in (c for e in root['events'] for k in e.get('competitions', []) for c in k['competitors']):
            t = c.get('team', {})
            if t.get('displayName', 'TBD') != 'TBD': out[t['id']] = (t['displayName'], t.get('logo', ''))
    return 'lacrosse/' + slug, out

src = open(os.path.join(ROOT, 'java/org/imdtv/iptvtv/data/sports/Espn.kt'), encoding='utf-8').read()
none = re.search(r'NO_TEAMS = setOf\((.*?)\)', src, re.S)[1]
ids = [KEYS.get(s, s.lower()) + '/' + i for s, i in re.findall(r'(?:sdb|more|followed)\(Sport\.(\w+), "(\d+)"', src) if 'Sport.' + s + ',' not in none + ',']
ids += ['soccer/' + i for i in re.findall(r'soccerDb\("(\d+)"', src)]
if CACHE: os.makedirs(CACHE, exist_ok=True)
with cf.ThreadPoolExecutor(4) as pool: teams = dict(pool.map(league, ids))
for k, parts in JOINED.items(): teams[k] = {i: t for p in parts for i, t in teams[p].items()}
for slug in ('mens-college-lacrosse', 'womens-college-lacrosse'): teams.update([lacrosse(slug)])
empty = [k for k, t in teams.items() if not t]
with open(os.path.join(ROOT, 'assets/sports_teams.txt'), 'w', encoding='utf-8') as f:
    f.write('# Written by tools/update-sports-teams.py from thesportsdb.com and ESPN. @league, then id|name|badge.\n')
    for k in sorted(teams):
        f.write('@' + k + '\n'); f.writelines(f'{i}|{n}|{b}\n' for i, (n, b) in sorted(teams[k].items(), key=lambda t: t[1][0]))
print(len(teams), 'leagues,', sum(map(len, teams.values())), 'teams; none found for:', *(empty or ['-']))
