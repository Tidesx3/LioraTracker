import { type ReactNode, useRef, useState } from 'react'
import { useLeavingGuard } from '../router'
import { useWords } from '../texts'
import { Declined } from '../data/source'
import type { Changed } from '../data/types'
import { Confirm } from './Dialog'
import { useHands } from './Hands'

/**
 * A form that's a page of its own: a routine's or a workout's. It keeps what was typed until it's saved or given up on
 * purpose, and never saves over what was changed elsewhere without asking.
 */
export function DraftForm(props: {
  title: string
  isChanged: boolean
  /** Why it can't be saved yet. */
  missing?: string
  onSave: (force: boolean) => Promise<Changed>
  onSaved: (id: string) => void
  onCancel: () => void
  children: ReactNode
}) {
  const { t } = useWords()
  const hands = useHands()
  const form = useRef<HTMLFormElement>(null)
  const [isBusy, setBusy] = useState(false)
  const [leave, setLeave] = useState<() => void>()
  const [isOutdated, setOutdated] = useState(false)
  useLeavingGuard(props.isChanged, (leave) => setLeave(() => leave))

  const save = async (force: boolean) => {
    if (props.missing) return hands.say(props.missing)
    setBusy(true)
    try {
      const saved = await props.onSave(force)
      props.onSaved(saved.id!)
    } catch (problem) {
      if (problem instanceof Declined && problem.why === 'changed_since') setOutdated(true)
      else hands.apologize(problem)
      setBusy(false)
    }
  }
  return (
    <form
      ref={form}
      className="detail draft"
      onSubmit={(event) => {
        event.preventDefault()
        void save(false)
      }}
      onKeyDown={(event) => {
        // Enter in a field is a habit, not a wish to be done.
        if (event.key === 'Enter' && event.target instanceof HTMLInputElement) event.preventDefault()
      }}
    >
      <header className="page-head">
        <h1>{props.title}</h1>
      </header>
      {props.children}
      <div className="save-bar">
        <button type="button" className="plain" onClick={props.onCancel}>
          {t.cancel}
        </button>
        <button type="submit" className="main-action" disabled={isBusy}>
          {t.save}
        </button>
      </div>
      {leave && (
        <Confirm
          title={t.discard.title}
          body={t.discard.body}
          yes={t.discard.yes}
          no={t.discard.no}
          isDangerous
          onNo={() => setLeave(undefined)}
          onYes={() => {
            setLeave(undefined)
            leave()
          }}
        />
      )}
      {isOutdated && (
        <Confirm
          title={t.outdated.title}
          body={t.outdated.body}
          yes={t.outdated.yes}
          no={t.outdated.no}
          isDangerous
          onNo={() => setOutdated(false)}
          onYes={() => {
            setOutdated(false)
            void save(true)
          }}
        />
      )}
    </form>
  )
}
