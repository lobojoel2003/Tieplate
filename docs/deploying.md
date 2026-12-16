# Running a Tieplate server

## With Docker Compose

```bash
git clone https://github.com/lobojoel2003/Tieplate.git && cd Tieplate
export TIEPLATE_DB_PASSWORD="$(openssl rand -hex 24)"
docker compose up -d
```

This starts PostgreSQL with PostGIS and the server on port 8080, using the
image published to `ghcr.io/lobojoel2003/tieplate-server`. To try it with the
fictional demo railroad instead, start it with `TIEPLATE_DEMO=true` on an empty
database and sign in as `demo.roadmaster` / `tieplate-demo`.

Put the server behind HTTPS (Caddy, nginx, a cloud load balancer) before
devices connect: the Android app refuses plain HTTP except to the emulator host
and localhost.

## Without Docker

Download `tieplate-server-<version>.zip` from the
[latest release](https://github.com/lobojoel2003/Tieplate/releases/latest),
unzip it, and run `bin/tieplate-server` with Java 17 or later and PostgreSQL 14+
with PostGIS 3.4+. The server applies its own migrations at start.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `TIEPLATE_DB_URL` | `jdbc:postgresql://localhost:5432/tieplate` | JDBC URL |
| `TIEPLATE_DB_USER` / `TIEPLATE_DB_PASSWORD` | `tieplate` / `tieplate` | Database login |
| `TIEPLATE_DB_POOL_SIZE` | `10` | Connection pool size |
| `PORT` or `TIEPLATE_PORT` | `8080` | HTTP port |
| `TIEPLATE_HOST` | `0.0.0.0` | Bind address |
| `TIEPLATE_DEMO` | `false` | Seed the fictional demo railroad on an empty database |
| `TIEPLATE_ADMIN_USER` / `TIEPLATE_ADMIN_PASSWORD` | unset | Create the first administrator when no users exist |
| `TIEPLATE_TOKEN_TTL_HOURS` | `720` | Sign-in token lifetime |
| `TIEPLATE_TILE_URL` | OpenStreetMap | Base map tiles for the dashboard; empty for the schematic view |
| `TIEPLATE_TILE_ATTRIBUTION` | `© OpenStreetMap contributors` | Tile attribution |
| `TIEPLATE_MAX_PHOTO_BYTES` | `15728640` | Largest photo upload |

The default OpenStreetMap tiles are fine for a handful of roadmasters; for
heavier use, point `TIEPLATE_TILE_URL` at your own tile server or a provider
whose terms fit, as the [OSM tile usage policy](https://operations.osmfoundation.org/policies/tiles/) asks.

## Loading your railroad

A railroad is described by one JSON file: the railroad, each line's centerline
and milepost calibration, and the segments you schedule inspections on. Start
from [`examples/reference.example.json`](examples/reference.example.json).

```bash
bin/tieplate-server import-reference my-railroad.json
TIEPLATE_ADMIN_USER=admin TIEPLATE_ADMIN_PASSWORD='a long passphrase' bin/tieplate-server serve
```

* `points` are WGS 84 latitude/longitude along the centerline, in milepost order.
  A point every few hundred feet on curves and every half mile on tangent is plenty.
* `calibration` maps meters along the line to mileposts (thousandths of a mile).
  Use every milepost sign you have; at least two.
* `segments` carry the class, track type and traffic flags that set the
  inspection frequency, and the number of turnouts that need § 213.235 inspections.

## Users and devices

```bash
TIEPLATE_NEW_USER_PASSWORD='a long passphrase' \
  bin/tieplate-server create-user <railroad-id> s.ortega "Sam Ortega" INSPECTOR "213.7(b) track inspector"
```

Roles: `INSPECTOR` signs records; `ROADMASTER` also sees users; `ADMIN` manages
users, keys and reference data. Each person signs with a key generated on their
device and registered at sign-in. If a device is lost, revoke its key; records
it signed earlier stay valid.

## Checking the ledger

```bash
bin/tieplate-server verify
```

Recomputes every hash, signature and chain link and exits non-zero on any
problem. Run it from cron and alert on failure; the dashboard shows the same
check in its header.

## Backups

Back up PostgreSQL as usual (`pg_dump`, or continuous archiving). A restored
backup verifies like the original: the hashes and signatures travel with the
rows. Keep the ledger head hash from your latest audit packet somewhere else;
it lets you show that a restored ledger is the one you exported.
