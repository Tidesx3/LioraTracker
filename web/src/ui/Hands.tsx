import { createContext, type ReactNode, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'
import { Declined } from '../data/source'
import type { Changed } from '../data/types'
import { useWords } from '../texts'
import { Confirm } from './Dialog'
import { Icon } from './Icon'

/** What a page can do besides showing. */
export interface Hands {
  /**
   * Changes the training by one of the server's operations, which agents have too, and answers what came of it. [said]
   * is shown then, with a way to undo it. When it couldn't be done, that's said, and there's no answer.
   */
  change(operation: string, what: object, said?: string): Promise<Changed | undefined>
  /** The same for what isn't training: who's let in, and the backups. */
  arrange(where: string, what?: object, said?: string): Promise<Changed | undefined>
  /** The same, but it throws the [Declined], for those who know more to do about it. */
  attempt(operation: string, what: object, said?: string): Promise<Changed>
  /** Undoes a change, or with [isRedo] makes it again. */
  turn(change: string, isRedo?: boolean): Promise<void>
  say(text: string): void
  /** Says why something wasn't done. */
  apologize(problem: unknown): void
}

const HandsContext = createContext<Hands | null>(null)

export function useHands(): Hands {
  const hands = useContext(HandsContext)
  if (!hands) throw new Error('Nothing to do anything with')
  return hands
}

interface Said {
  text: string
  /** What an undo takes back. */
  change?: string
  isProblem?: boolean
}

const STAYS = 8_000

export function HandsProvider(props: {
  change: (where: string, what: object) => Promise<Changed>
  /** Something is different now, so what the pages show has to be asked again. */
  onChanged: () => void
  children: ReactNode
}) {
  const { t } = useWords()
  const [said, setSaid] = useState<Said>()
  /** A change that was made to again since: whether it's turned anyway. */
  const [asking, setAsking] = useState<{ change: string; isRedo: boolean }>()
  // Hands stay the same ones, whatever language or page they work in.
  const now = useRef({ ...props, t })
  now.current = { ...props, t }

  const hands = useMemo(() => {
    const apologize = (problem: unknown) => {
      if (!(problem instanceof Declined)) throw problem
      setSaid({ text: now.current.t.declined[problem.why], isProblem: true })
    }
    const doing = async (where: string, what: object, text?: string) => {
      const changed = await now.current.change(where, what)
      now.current.onChanged()
      if (text) setSaid({ text, change: changed.changeId })
      return changed
    }
    const orSaid = (work: Promise<Changed>) =>
      work.catch((problem: unknown) => {
        apologize(problem)
        return undefined
      })
    const turning = async (change: string, isRedo: boolean, force: boolean) => {
      const { t } = now.current
      try {
        await doing('do/undo_change', { change, redo: isRedo, force }, undefined)
        setSaid({ text: isRedo ? t.redone : t.undone })
      } catch (problem) {
        if (problem instanceof Declined && problem.why === 'changed_since') setAsking({ change, isRedo })
        else apologize(problem)
      }
    }
    return {
      attempt: (operation, what, text) => doing(`do/${operation}`, what, text),
      change: (operation, what, text) => orSaid(doing(`do/${operation}`, what, text)),
      arrange: (where, what = {}, text) => orSaid(doing(where, what, text)),
      turn: (change, isRedo = false) => turning(change, isRedo, false),
      say: (text) => setSaid({ text }),
      apologize,
      turning,
    } satisfies Hands & { turning: typeof turning }
  }, [])

  const hush = useCallback(() => setSaid(undefined), [])
  return (
    <HandsContext value={hands}>
      {props.children}
      <Toast said={said} onUndo={(change) => void hands.turn(change)} onGone={hush} />
      {asking && (
        <Confirm
          title={t.since.title}
          body={asking.isRedo ? t.since.redoBody : t.since.undoBody}
          yes={asking.isRedo ? t.since.redo : t.since.undo}
          no={t.since.leave}
          onNo={() => setAsking(undefined)}
          onYes={() => {
            setAsking(undefined)
            void hands.turning(asking.change, asking.isRedo, true)
          }}
        />
      )}
    </HandsContext>
  )
}

/** A word on what just happened. It goes by itself, but not from under a pointer or a finger. */
function Toast({ said, onUndo, onGone }: { said?: Said; onUndo: (change: string) => void; onGone: () => void }) {
  const { t } = useWords()
  const [isHeld, setHeld] = useState(false)
  const place = useRef<HTMLDivElement>(null)
  // Shown anew each time, it's above whatever dialog opened meanwhile.
  useEffect(() => {
    const it = place.current!
    if (it.matches(':popover-open')) it.hidePopover()
    if (said) it.showPopover()
  }, [said])
  useEffect(() => {
    if (!said || isHeld) return
    const timer = setTimeout(onGone, STAYS)
    return () => clearTimeout(timer)
  }, [said, isHeld, onGone])
  // One that's gone can't be held any more.
  useEffect(() => setHeld(false), [said])
  return (
    <>
      {/* A screen reader only hears what changes in a place that was there before. */}
      <p className="sr-only" role="status">
        {said?.text}
      </p>
      <div ref={place} popover="manual" className="toasts">
        {said && (
          <div
            key={said.text + said.change}
            className={`toast ${said.isProblem ? 'is-problem' : ''}`}
            onPointerEnter={() => setHeld(true)}
            onPointerLeave={() => setHeld(false)}
          >
            <Icon name={said.isProblem ? 'warning' : 'check'} size={20} />
            <span>{said.text}</span>
            {said.change && (
              <button type="button" onClick={() => onUndo(said.change!)}>
                {t.undo}
              </button>
            )}
            <button type="button" className="toast-close" aria-label={t.close} onClick={onGone}>
              <Icon name="close" size={18} />
            </button>
          </div>
        )}
      </div>
    </>
  )
}
