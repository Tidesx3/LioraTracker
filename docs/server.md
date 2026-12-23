# Liora at home

Liora has a small server for a computer of your own. Your phones sync with it in the background, like with Google
Drive, and it keeps all your training there: workouts, routines, exercises, measurements and progress photos. Open it
in a browser to look at all of that on a big screen, and to change it. It backs everything up every night. AI agents
such as Claude Code and Hermes can work with it: ask one for a weekly review, or for a new push day, and the routine
turns up on your phone.

It's yours alone: one server for one person, no account anywhere, nothing sent to anyone else. Google Drive can stay
on next to it, as a second place with a copy.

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
twice a day; pulling down the Train tab syncs right away. Connect more phones the same way; they all end up with the
same data. The code on the page changes every time it's used and works for 20 minutes; the page renews it by itself.

The image comes with Liora's releases. `ghcr.io/tidesx3/liora-server:edge` is one built between releases, for trying
things out: `echo "LIORA_IMAGE=ghcr.io/tidesx3/liora-server:edge" >> .env`.

## Your training in the browser

`http://<the machine's address>:5467` is Liora in the browser, on a computer or a phone, once you've signed in with the
password: how the week is going and what's next, every workout with what you did last time under each set, your progress
and records, the exercises, and your measurements and photos. It's in the language of your browser (or the one you pick
at the bottom), in the units you use on the phone, and keeps up with it by itself. You stay signed in for 30 days.

You can also change things there, with a keyboard and room for a whole routine at once:

- **Routines:** make and edit them, put them in folders, turn a folder into a rotation, and drag everything into the
  order you like.
- **Workouts:** correct one, add one you forgot to log, or make it a routine.
- **Exercises:** your own ones, notes, rests and weight steps, and replacing one everywhere.
- **Body:** measurements for any day, and photos.

What you change reaches the phone with its next sync, at the latest when you open Liora. Every change can be undone,
right after it or for 30 days on the server's page. If the phone or an agent changed the same routine or workout while
you had it open, Liora asks before it saves over that.

It shows finished workouts, as of the phone's last sync: logging one as you train is for the phone, and so are the
settings.

**Home server**, at the bottom left, leads to the server's own page: the phones, AI agents, what was changed, and
backups. "The page" below is that one.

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

## AI agents

An agent you connect reads your training here and works on it with you: "How was my week?", "Why is my bench stuck?",
"Make me a push day for the hotel gym", "Swap the barbell row for the cable row everywhere". It speaks to the server over
[MCP](https://modelcontextprotocol.io), so there's nothing to install and no file to pass around. What it changes
reaches the phone with its next sync, at the latest when you open Liora.

**To connect one**, open the server's page at its address in your network (not `localhost`, unless the agent runs on
that machine), find **AI agents › Connect an agent**, give it a name and choose what it may do:

- **Read and change:** everything you can change in Liora yourself, and more, such as many changes at once.
- **Only read:** it sees everything and changes nothing.

The page then shows what to do, with the address and the agent's own token filled in. The token is shown only then, and
the server keeps just a hash of it. Whoever has it gets at your training, so treat it like a password.

**Claude Code:** run the line from the page in a terminal, then start Claude Code anew:

```sh
claude mcp add --transport http --scope user liora http://192.168.1.10:5467/mcp --header "Authorization: Bearer <token>"
```

`/mcp` in Claude Code shows whether it's connected. The weekly review is there as a prompt too: type `/` and look for
`weekly_review`. Allow the reading tools for good if it keeps asking; leave it asking for the ones that change something
if you'd like to see each change first.

**Hermes:** add this to `~/.hermes/config.yaml`, then send `/reload-mcp` in a chat:

```yaml
mcp_servers:
  liora:
    url: "http://192.168.1.10:5467/mcp"
    headers:
      Authorization: "Bearer <token>"
```

Hermes can do it on a schedule, too: ask it to send you the review every Sunday evening.

**Any other agent** that speaks MCP over HTTP (the streamable kind) needs the same two: the address with `/mcp` at its
end, and the header `Authorization: Bearer <token>`. The machine it runs on has to reach your server.

**Chats in the Claude apps** (claude.ai, on the desktop and the phone) can't reach a server at home: their connectors
call from Anthropic's computers, not from yours, so it would need a public address with HTTPS, which this guide advises
against. The desktop app's Code tab is Claude Code, so it works there.

### What an agent can and can't do

It can change routines, folders and rotations, progression, workouts, exercises, measurements, photos, gyms and
settings; add workouts and import exports from Hevy and Strong; and go back to an earlier copy. There's a trial for
every change that says what it would do. Weights it suggests are checked against what your gym can load and what you've
lifted lately, and it gets a warning when one is off.

It can't get at what's only on your phone: the workout in progress until you finish it, which gym you're at, and the
phone's permissions. And it can't let anyone in, disconnect a phone, or delete backups and copies.

Your training goes to whichever AI the agent uses, as far as it reads it: with Claude Code to Anthropic, with Hermes to
the model you gave it. Photos only go there when the agent opens one.

### When it got something wrong

- **Undo it.** The page lists what agents and you changed here, each with an Undo button, for 30 days. Or tell the agent
  to undo it. If something was changed again since, you're asked first. An undone change can be made again.
- **Go back to a copy.** Before anything is changed here, the server makes a copy of everything; what's done within ten
  minutes shares one. If the copy can't be made, nothing is changed. They're kept for 30 days in
  `/data/backups/before-agents`, apart from the nightly ones, and an agent can go back to any of them for you.

**To disconnect an agent**, find it on the page. Its token stops working right away, and what it changed stays. In Claude
Code, also take the server out: `claude mcp remove liora -s user`.

### For scripts

Everything agents can do is also a plain HTTP API, with the same token: `POST /api/v1/<tool>` with the arguments as
JSON. `/api/v1/openapi.json` describes all of it.

```sh
curl -s http://192.168.1.10:5467/api/v1/get_training_summary \
  -H "Authorization: Bearer <token>" -H "Content-Type: application/json" -d '{"period": "week"}'
```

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

**Pictures of exercises** come from the internet: the server gets each one from GitHub the first time a page shows it and
keeps it in `/data/pictures`, so your browser only ever asks your server. Without internet you see the exercise's first
letter instead. They take up to about 110 MB if you look at every exercise, aren't in the backups, and can be deleted:
the server gets them again.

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

With JDK 21, the Android SDK (the app's build shares the project) and Node 22.12 or newer (for the web app), from the
root of this repository:

```sh
./gradlew :server:installDist
docker build -t liora-server server
server/smoke-test.sh liora-server      # starts it, sets a password, restarts it, and cleans up after itself
```

Without Docker, `server/build/install/liora-server/bin/liora-server` runs it on Java 21, with everything in `./data`
or the folder `LIORA_DATA` names.
