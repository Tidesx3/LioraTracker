import { useRef, useState } from 'react'
import type { ServerPage } from '../data/types'
import { useWords } from '../texts'
import { Dialog } from '../ui/Dialog'
import { Choices, Field } from '../ui/fields'
import { useHands } from '../ui/Hands'
import { Icon } from '../ui/Icon'

/** Lets an agent in: who it is and what it may do, then what to give it, until it says hello. */
export function AgentDialog({ server, onClose }: { server: ServerPage; onClose: () => void }) {
  const { t } = useWords()
  const hands = useHands()
  const [name, setName] = useState('Claude')
  const [may, setMay] = useState<'write' | 'read'>('write')
  const [isBusy, setBusy] = useState(false)
  const [letIn, setLetIn] = useState<{ id: string; token: string }>()
  const connect = async () => {
    setBusy(true)
    const done = await hands.arrange('agents', { name, mayWrite: may === 'write' })
    setBusy(false)
    if (done?.id && done.token) setLetIn({ id: done.id, token: done.token })
  }
  if (!letIn) {
    return (
      <Dialog
        title={t.home.connectAgent}
        onClose={onClose}
        onDone={() => void connect()}
        actions={
          <>
            <button type="button" className="plain" onClick={onClose}>
              {t.cancel}
            </button>
            <button type="submit" className="main-action" disabled={isBusy}>
              {t.home.connect}
            </button>
          </>
        }
      >
        <Field label={t.name}>
          <input
            className="input"
            required
            maxLength={60}
            list="agents"
            value={name}
            onFocus={(event) => event.target.select()}
            onChange={(event) => setName(event.target.value)}
          />
        </Field>
        <datalist id="agents">
          <option value="Claude" />
          <option value="Hermes" />
        </datalist>
        <Choices
          label={t.home.may}
          value={may}
          onChange={setMay}
          options={[
            { value: 'write', label: t.home.mayWrite, hint: t.home.mayWriteHint },
            { value: 'read', label: t.home.mayRead, hint: t.home.mayReadHint },
          ]}
        />
      </Dialog>
    )
  }
  const called = name.trim()
  const isHere = server.agents.find((agent) => agent.id === letIn.id)?.seen !== undefined
  const address = `${server.address}/mcp`
  const claude = {
    title: 'Claude Code',
    body: t.home.claudeBody,
    text: `claude mcp add --transport http --scope user liora ${address} --header "Authorization: Bearer ${letIn.token}"`,
  }
  const hermes = {
    title: 'Hermes',
    body: t.home.hermesBody,
    text: `mcp_servers:\n  liora:\n    url: "${address}"\n    headers:\n      Authorization: "Bearer ${letIn.token}"`,
  }
  // Whichever was named comes first.
  const ways = /hermes/i.test(called) ? [hermes, claude] : [claude, hermes]
  return (
    <Dialog
      title={t.home.connecting(called)}
      onClose={onClose}
      isWide
      actions={
        <button type="button" className={isHere ? 'main-action' : 'plain'} onClick={onClose}>
          {t.done}
        </button>
      }
    >
      <p className={`agent-state ${isHere ? 'is-here' : ''}`} role="status">
        {isHere ? <Icon name="check" size={20} /> : <i className="pulse" />}
        {isHere ? t.home.isHere(called) : t.home.waiting(called)}
      </p>
      <p>{t.home.tokenOnce}</p>
      {!server.qr && <p className="hint is-missing">{t.home.agentLocal}</p>}
      {ways.map((way) => (
        <section key={way.title} className="way">
          <h3>{way.title}</h3>
          <p className="quiet">{way.body}</p>
          <Copyable text={way.text} />
        </section>
      ))}
      <section className="way">
        <h3>{t.home.other}</h3>
        <p className="quiet">{t.home.otherBody}</p>
        <Copyable text={address} />
        <Copyable text={letIn.token} />
      </section>
    </Dialog>
  )
}

/** Something to take along, and a button that does. */
function Copyable({ text }: { text: string }) {
  const { t } = useWords()
  const code = useRef<HTMLElement>(null)
  const [isCopied, setCopied] = useState(false)
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text)
    } catch {
      // Over plain http there's no clipboard, but what's selected can still be copied.
      getSelection()?.selectAllChildren(code.current!)
      document.execCommand('copy')
    }
    setCopied(true)
    setTimeout(() => setCopied(false), 2_000)
  }
  return (
    <div className="copyable">
      <pre>
        <code ref={code}>{text}</code>
      </pre>
      <button type="button" className="tonal" onClick={() => void copy()}>
        {isCopied ? t.home.copied : t.home.copy}
      </button>
    </div>
  )
}
