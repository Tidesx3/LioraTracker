import { type ReactNode, useEffect, useState } from 'react'
import type { Api } from '../data/types'
import type { Figured } from '../texts'
import { Icon, type IconName } from './Icon'

/** A card: a pane of glass on the page. */
export function Pane(props: {
  title?: ReactNode
  aside?: ReactNode
  className?: string
  children: ReactNode
  label?: string
}) {
  return (
    <section className={`pane ${props.className ?? ''}`} aria-label={props.label}>
      {props.title !== undefined && (
        <header className="pane-head">
          <h2>{props.title}</h2>
          {props.aside}
        </header>
      )}
      {props.children}
    </section>
  )
}

/** Figures with their units set small, as in the app. */
export function Figure({ of, className = '' }: { of: Figured | Figured[]; className?: string }) {
  const figures = (Array.isArray(of[0]) ? of : [of]) as Figured[]
  return (
    <span className={`figure ${className}`}>
      {figures.map(([figure, unit], nth) => (
        <span key={nth}>
          {figure}
          {unit && <small>{unit}</small>}
        </span>
      ))}
    </span>
  )
}

export function Stat(props: { label: string; value: Figured | Figured[]; below?: ReactNode }) {
  return (
    <div className="stat">
      <dt>{props.label}</dt>
      <dd>
        <Figure of={props.value} />
      </dd>
      {props.below && <dd className="stat-below">{props.below}</dd>}
    </div>
  )
}

/** The first letter of something on a tonal square. */
export function LetterTile({ name, isRecord = false }: { name: string; isRecord?: boolean }) {
  return (
    <span className={`tile ${isRecord ? 'tile-record' : ''}`} aria-hidden="true">
      {isRecord ? <Icon name="trophy" size={20} /> : name.charAt(0)}
    </span>
  )
}

/** An exercise's photo, over its first letter: that's what stays when there's none, or it can't be had right now. */
export function ExerciseTile({ name, picture }: { name: string; picture?: string }) {
  const [missing, setMissing] = useState<string>()
  return (
    <span className="tile" aria-hidden="true">
      {name.charAt(0)}
      {picture && picture !== missing && (
        <img src={picture} alt="" loading="lazy" decoding="async" onError={() => setMissing(picture)} />
      )}
    </span>
  )
}

export function Chip(props: {
  icon?: IconName
  tone?: 'plain' | 'record' | 'good' | 'warm' | 'accent'
  children: ReactNode
}) {
  return (
    <span className={`chip chip-${props.tone ?? 'plain'}`}>
      {props.icon && <Icon name={props.icon} size={16} />}
      {props.children}
    </span>
  )
}

/** One of a few, chosen on a strip of glass; the choice slides over. */
export function Segments<Value extends string>(props: {
  label: string
  value: Value
  options: { value: Value; label: string }[]
  onChange: (value: Value) => void
  className?: string
}) {
  const at = props.options.findIndex((option) => option.value === props.value)
  return (
    <div
      className={`segments ${props.className ?? ''}`}
      role="radiogroup"
      aria-label={props.label}
      style={{ '--count': props.options.length, '--at': at } as React.CSSProperties}
    >
      {props.options.map((option) => (
        <label key={option.value}>
          <input
            type="radio"
            name={props.label}
            checked={option.value === props.value}
            onChange={() => props.onChange(option.value)}
          />
          <span>{option.label}</span>
        </label>
      ))}
    </div>
  )
}

export function RoundButton(props: { icon: IconName; label: string; onClick: () => void; disabled?: boolean }) {
  return (
    <button
      type="button"
      className="round"
      aria-label={props.label}
      title={props.label}
      onClick={props.onClick}
      disabled={props.disabled}
    >
      <Icon name={props.icon} />
    </button>
  )
}

export function Empty(props: { icon: IconName; title: string; body?: string; children?: ReactNode }) {
  return (
    <div className="empty">
      <span className="empty-mark">
        <Icon name={props.icon} size={32} />
      </span>
      <h2>{props.title}</h2>
      {props.body && <p>{props.body}</p>}
      {props.children}
    </div>
  )
}

/**
 * What the server answers, asked again whenever [api] is a new one or [what] is asked about changes, or [look] is
 * another one. The last answer stays until the next is there; when there's none to show, Unlucky says so.
 */
export function useAnswer<Answer>(
  api: Api,
  ask: (api: Api) => Promise<Answer>,
  what = '',
  look = 0,
): { answer: Answer } | undefined {
  const [known, setKnown] = useState<{ what: string; answer: Answer } | { what: string; problem: unknown }>()
  useEffect(() => {
    let isWanted = true
    ask(api).then(
      (answer) => {
        if (isWanted) setKnown({ what, answer })
      },
      (problem: unknown) => {
        // Something older about the same is better than nothing.
        if (isWanted) setKnown((before) => (before && before.what === what ? before : { what, problem }))
      },
    )
    return () => {
      isWanted = false
    }
    // [ask] is another function each time, but asks the same.
  }, [api, what, look])
  if (known && 'problem' in known) throw known.problem
  return known
}
