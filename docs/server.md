# Liora at home

Liora has a small server for a computer of your own. Your phones sync with it in the background, like with Google
Drive, and it keeps all your training there: workouts, routines, exercises, measurements and progress photos. It
backs everything up every night, and it has a page in the browser for connecting phones and downloading backups.

It's yours alone: one server for one person, no account anywhere, nothing sent to anyone else. Google Drive can stay
on next to it, as a second place with a copy.

Still to come: AI agents reading and changing your training over MCP, and a web app to look at it. See
[PLAN.md](PLAN.md), Phase 5.

## What you need

- A machine that's always on and runs **Docker** with Compose, for example a small Linux VM on Proxmox (1 CPU, 1 GB of
  memory and 10 GB of disk are plenty). It can be a PC (x86-64) or an ARM board (arm64).
- An address in your network that stays the same: give the machine a fixed one in your router.
- Liora on the phone, at the server's version or close to it.

## Setting it up

1. Make a folder for it and get [compose.yml](../server/compose.yml):

   ```sh
   mkdir liora && cd liora
   curl -fLO https://raw.githubusercontent.com/Tidesx3/LioraTracker/main/server/compose.yml
   ```

2. Tell it your time zone, so "every night" is your night:

   ```sh
   echo "TZ=Europe/Berlin" > .env
   ```

3. Start it, and look at its log for the **setup code**:

   ```sh
   docker compose up -d
   docker compose logs
   ```

4. Open `http://<the machine's address>:5467` in a browser, enter the setup code and choose a password (10 characters
   or more).

5. The page now shows a QR code. On the phone, open **Settings › Sync › Your server › Scan the code**. You can also type
   in the address and the code under it. Since Android 17 the phone asks whether Liora may reach devices in your
   network: allow it, or it can't get to the server.

The first sync sends everything the phone has. After that Liora syncs after each workout, when you open or leave it, and
twice a day. Connect more phones the same way; they all end up with the same data. The code on the page changes every
time it's used and works for 20 minutes; the page renews it by itself.

The image comes with Liora's releases. `ghcr.io/tidesx3/liora-server:edge` is one built between releases, for trying
things out: `echo "LIORA_IMAGE=ghcr.io/tidesx3/liora-server:edge" >> .env`.

## Away from home

At the gym the phone can't reach a server at home. That's fine: it syncs when you're back, and Google Drive works from
anywhere if you use both.

To sync from anywhere, put the machine and the phone into a VPN of your own.
**Don't open the server's port to the internet** in your router. With [Tailscale](https://tailscale.com), on the
machine:

```sh
sudo tailscale serve --bg 5467
tailscale serve status      # shows the address, https://<machine>.<your tailnet>.ts.net
```

Then have the page hand out that address, and scan its code once more on the phone (disconnect first). It's still the
same server, and nothing is lost or doubled:

```sh
echo "LIORA_URL=https://<machine>.<your tailnet>.ts.net" >> .env
docker compose up -d
```

Behind another reverse proxy, pass on the host (`Host` or `X-Forwarded-Host`) and `X-Forwarded-Proto`, or signing in on
the page won't work.

**Without HTTPS**, as at `http://192.168.1.10:5467`, someone in your own network who listens in could read what a
phone sends. Liora therefore only uses plain HTTP with addresses in a home network or a VPN, and wants HTTPS for
anything else.

## Backups

Every night at 3 the server makes a backup if something changed since the last one, and keeps those of the last
**7 days, 4 weeks and 12 months**. Each is two files in `/data/backups`:

- `liora-<date>.zip`: all your training and photos, the same file the app makes under **Settings › Your data**. It's readable JSON inside.
- `server-<date>.db`: the server's own records, such as which phones are connected.

The page lists the backups to download, and has a button to make one now.

**To restore one**, download the ZIP on the phone and open it with **Settings › Your data › Restore a backup**. That adds what's
missing and never overwrites something newer; the phone then syncs it to the server.

The backups are on the same disk as the server, so they help against mistakes but not against a dead disk. Back up
the whole VM too (Proxmox does that on a schedule), or copy them somewhere else now and then:

```sh
docker compose cp liora:/data/backups ./liora-backups
```

**If the server is gone**, set up a new one and connect the phone to it: everything on the phone goes there. **If the
phone is gone**, connect the new one: everything on the server comes to it.

## Looking after it

**Update** the server when you update the app:

```sh
docker compose pull && docker compose up -d
```

A phone on a newer Liora can sync things an older server doesn't know yet. The server keeps them safe, but the page then
asks you to update it.

**Forgot the password?** Take it away, then set a new one on the page with the new code from the log. Phones stay
connected:

```sh
docker compose exec liora liora-server reset-password
docker compose logs --tail 5
```

**Lost a phone?** Open the page, find it in the list and disconnect it. It can't sync from then on.

**Stop it** with `docker compose down`; your data stays in the volume. `docker compose down --volumes` deletes it,
backups included.

**Your data in a folder** you can see, instead of a Docker volume: replace `data:/data` in compose.yml with
`./data:/data` and give the folder to the user the server runs as, with `mkdir data && sudo chown 1000:1000 data`.
Keep it on a local disk: SQLite, the database inside, breaks on network shares (NFS, SMB).

## Settings

In `.env` next to compose.yml, then `docker compose up -d`:

| Setting | What it does |
| --- | --- |
| `TZ` | Your time zone, for the nightly backup and the times on the page. UTC without it. |
| `LIORA_URL` | The address phones are given, when it isn't the one you open the page at. |
| `LIORA_IMAGE` | Another image or version, such as `ghcr.io/tidesx3/liora-server:0.5.0`. |

## Building it yourself

With JDK 21 and the Android SDK (the app's build shares the project), from the root of this repository:

```sh
./gradlew :server:installDist
docker build -t liora-server server
server/smoke-test.sh liora-server      # starts it, sets a password, restarts it, and cleans up after itself
```

Without Docker, `server/build/install/liora-server/bin/liora-server` runs it on Java 21, with everything in `./data`
or the folder `LIORA_DATA` names.
