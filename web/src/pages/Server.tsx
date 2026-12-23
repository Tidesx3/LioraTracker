import { useEffect, useState } from 'react'
import type { Api, BackupKept, ChangeMade, Connected, Moment, ServerPage, ThingChanged } from '../data/types'
import { link } from '../router'
import { useWords } from '../texts'
import { Confirm } from '../ui/Dialog'
import { useHands } from '../ui/Hands'
import { Icon } from '../ui/Icon'
import { Chip, Empty, LetterTile, Pane, useAnswer } from '../ui/parts'
import { AgentDialog } from './AgentDialog'

const LOOK_EVERY = 3_000

/** Phones, agents, what was changed, and backups. It looks again and again, so a phone that connects just appears. */
export function Server({ api, now, isDemo }: { api: Api; now: Moment; isDemo: boolean }) {
  const { t } = useWords()
  const [looks, setLooks] = useState(0)
  useEffect(() => {
    const timer = setInterval(() => {
      if (!document.hidden) setLooks((before) => before + 1)
    }, LOOK_EVERY)
    return () => clearInterval(timer)
  }, [])
  const asked = useAnswer(api, (api) => api.server(), '', looks)
  const server = asked?.answer
  if (!server) return null
  return (
    <div className="server-page">
      <header className="page-head">
        <h1>{t.server}</h1>
      </header>
      {server.newerPhone && <Warning text={t.home.newerPhone} />}
      {server.backupFailed && <Warning text={t.home.backupFailed} />}
      <div className="server-columns">
        <div>
          <Phones server={server} now={now} />
          <Backups backups={server.backups} />
        </div>
        <div>
          <Agents server={server} now={now} />
          <Changes changes={server.changes} now={now} />
        </div>
      </div>
      <footer className="server-foot">
        <small>{t.home.version(server.version)}</small>
        {!isDemo && (
          <form method="post" action="/sign-out">
            <button type="submit" className="plain">
              {t.home.signOut}
            </button>
          </form>
        )}
      </footer>
    </div>
  )
}

const Warning = ({ text }: { text: string }) => (
  <p className="lost" role="status">
    <Icon name="warning" size={20} />
    {text}
  </p>
)

function Phones({ server, now }: { server: ServerPage; now: Moment }) {
  const { t } = useWords()
  const [isAdding, setAdding] = useState(false)
  // The first one is what the page is for until it's there.
  const isOpen = isAdding || server.phones.length === 0
  return (
    <Pane
      title={t.home.phones}
      aside={
        server.phones.length > 0 && (
          <button type="button" className="tonal" aria-expanded={isOpen} onClick={() => setAdding(!isAdding)}>
            {isAdding ? t.done : t.home.connectPhone}
          </button>
        )
      }
    >
      {server.phones.length > 0 && <ConnectedRows all={server.phones} kind="phones" now={now} />}
      {isOpen && <Pairing server={server} />}
    </Pane>
  )
}

/** The way in for a phone: something to scan, and the same to type. */
function Pairing({ server }: { server: ServerPage }) {
  const { t } = useWords()
  const { qr } = server
  return (
    <div className="pairing">
      {qr && (
        <svg
          className="qr"
          viewBox={`-3 -3 ${qr.size + 6} ${qr.size + 6}`}
          shapeRendering="crispEdges"
          role="img"
          aria-label={t.home.qr}
        >
          <path d={qr.path} />
        </svg>
      )}
      <div>
        <h3>{t.home.connectPhone}</h3>
        <ol className="steps">
          {t.home.steps.map((step) => (
            <li key={step}>{step}</li>
          ))}
        </ol>
        {!qr && <p className="hint is-missing">{t.home.local}</p>}
        <dl className="to-type">
          <div>
            <dt>{t.home.address}</dt>
            <dd>{server.address}</dd>
          </div>
          <div>
            <dt>{t.home.code}</dt>
            <dd>{server.code}</dd>
          </div>
        </dl>
      </div>
    </div>
  )
}

function ConnectedRows({ all, kind, now }: { all: Connected[]; kind: 'phones' | 'agents'; now: Moment }) {
  const { t, ago } = useWords()
  const hands = useHands()
  const [leaving, setLeaving] = useState<Connected>()
  return (
    <>
      <ul className="rows">
        {all.map((one) => (
          <li key={one.id} className="row">
            <LetterTile name={one.name} />
            <span className="row-text">
              <b>{one.name}</b>
              <small>
                {[
                  kind === 'agents' && (one.mayWrite ? t.home.writes : t.home.reads),
                  one.seen ? t.home.seen(ago(one.seen, now)) : t.home.neverHere,
                ]
                  .filter(Boolean)
                  .join(' · ')}
              </small>
            </span>
            <button type="button" className="plain" onClick={() => setLeaving(one)}>
              {t.home.disconnect}
            </button>
          </li>
        ))}
      </ul>
      {leaving && (
        <Confirm
          title={t.home.disconnectTitle(leaving.name)}
          body={kind === 'phones' ? t.home.phoneLeaves : t.home.agentLeaves}
          yes={t.home.disconnect}
          isDangerous
          onNo={() => setLeaving(undefined)}
          onYes={() => {
            setLeaving(undefined)
            void hands.arrange(
              `${kind}/${encodeURIComponent(leaving.id)}/disconnect`,
              {},
              t.home.disconnected(leaving.name),
            )
          }}
        />
      )}
    </>
  )
}

function Agents({ server, now }: { server: ServerPage; now: Moment }) {
  const { t } = useWords()
  const [isConnecting, setConnecting] = useState(false)
  return (
    <Pane
      title={t.home.agents}
      aside={
        <button type="button" className="tonal" onClick={() => setConnecting(true)}>
          {t.home.connectAgent}
        </button>
      }
    >
      {server.agents.length === 0 ? (
        <p className="quiet">{t.home.noAgents}</p>
      ) : (
        <ConnectedRows all={server.agents} kind="agents" now={now} />
      )}
      {isConnecting && <AgentDialog server={server} onClose={() => setConnecting(false)} />}
    </Pane>
  )
}

const FIRST_CHANGES = 8
const FIRST_THINGS = 4

/** What was done here, by agents and on these pages, each with its way back. */
function Changes({ changes, now }: { changes: ChangeMade[]; now: Moment }) {
  const { t, ago } = useWords()
  const hands = useHands()
  const [isAll, setAll] = useState(false)
  const [busy, setBusy] = useState<string>()
  if (changes.length === 0) return null
  return (
    <Pane title={t.home.changes} aside={<small>{t.home.changesHint}</small>}>
      <ul className="changes">
        {(isAll ? changes : changes.slice(0, FIRST_CHANGES)).map((change) => (
          <li key={change.id} className={change.undone ? 'is-undone' : ''}>
            <div>
              <small>
                <b>{change.by ?? t.home.you}</b> · {ago(change.at, now)}
                {change.undone && ` · ${t.home.isUndone}`}
              </small>
              <ul>
                {change.things.slice(0, FIRST_THINGS).map((thing) => (
                  <li key={thing.what + thing.id}>
                    <Thing thing={thing} isUndone={change.undone} />
                  </li>
                ))}
                {change.things.length > FIRST_THINGS && (
                  <li className="quiet">{t.home.more(change.things.length - FIRST_THINGS)}</li>
                )}
              </ul>
            </div>
            {change.canTurn && (
              <button
                type="button"
                className="plain"
                disabled={busy === change.id}
                onClick={() => {
                  setBusy(change.id)
                  void hands.turn(change.id, change.undone).finally(() => setBusy(undefined))
                }}
              >
                {change.undone ? t.redo : t.undo}
              </button>
            )}
          </li>
        ))}
      </ul>
      {!isAll && changes.length > FIRST_CHANGES && (
        <button type="button" className="tonal" onClick={() => setAll(true)}>
          {t.progress.showMore(changes.length - FIRST_CHANGES)}
        </button>
      )}
    </Pane>
  )
}

const PAGE_OF = { workouts: 'history', routines: 'routines', exercises: 'exercises' } as const

function Thing({ thing, isUndone }: { thing: ThingChanged; isUndone: boolean }) {
  const { t, shortDay } = useWords()
  const { what, did, name, day } = thing
  const label = [t.home.part[what], name && t.quoted(name), day && shortDay(day)].filter(Boolean).join(' ')
  // It's there unless it was deleted, or its adding was undone.
  const isThere = (did === 'deleted') === isUndone
  const page = what in PAGE_OF ? PAGE_OF[what as keyof typeof PAGE_OF] : undefined
  return (
    <>
      {page && (did === 'changed' || isThere) ? <a href={link(page, thing.id)}>{label}</a> : label}{' '}
      <Chip tone={did === 'added' ? 'good' : did === 'deleted' ? 'warm' : 'plain'}>{t.home.did[did]}</Chip>
    </>
  )
}

const FIRST_BACKUPS = 3

function Backups({ backups }: { backups: BackupKept[] }) {
  const words = useWords()
  const { t } = words
  const hands = useHands()
  const [isAll, setAll] = useState(false)
  const [isBusy, setBusy] = useState(false)
  const make = async () => {
    setBusy(true)
    await hands.arrange('backups', {}, t.home.backedUp)
    setBusy(false)
  }
  return (
    <Pane
      title={t.home.backups}
      aside={
        <button type="button" className="tonal" disabled={isBusy} onClick={() => void make()}>
          {t.home.backUp}
        </button>
      }
    >
      <p className="quiet">{t.home.backupsBody}</p>
      {backups.length === 0 ? (
        <Empty icon="history" title={t.home.noBackups} />
      ) : (
        <ul className="rows">
          {(isAll ? backups : backups.slice(0, FIRST_BACKUPS)).map((backup) => (
            <li key={backup.name}>
              <a className="row" href={`/backups/${encodeURIComponent(backup.name)}`} download={backup.name}>
                <span className="row-text">
                  <b>{words.recentDay(backup.at.slice(0, 10))}</b>
                  <small>
                    {words.time(backup.at)} · {words.size(backup.bytes)}
                  </small>
                </span>
                <Icon name="download" size={20} />
                <span className="sr-only">{t.home.download}</span>
              </a>
            </li>
          ))}
        </ul>
      )}
      {!isAll && backups.length > FIRST_BACKUPS && (
        <button type="button" className="tonal" onClick={() => setAll(true)}>
          {t.progress.showMore(backups.length - FIRST_BACKUPS)}
        </button>
      )}
    </Pane>
  )
}
