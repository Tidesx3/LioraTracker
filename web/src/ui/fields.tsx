import { type ComponentProps, type ReactNode, useEffect, useRef, useState } from 'react'
import { useWords } from '../texts'

/** A field under its name. */
export function Field(props: { label: string; hint?: ReactNode; className?: string; children: ReactNode }) {
  return (
    <label className={`field ${props.className ?? ''}`}>
      <span>{props.label}</span>
      {props.children}
      {props.hint && <small>{props.hint}</small>}
    </label>
  )
}

/** What a text says, or that it says nothing that fits. */
export type Read<Value> = { value: Value | undefined } | 'wrong'

type Typed<Value> = Omit<ComponentProps<'input'>, 'value' | 'onChange'> & {
  value: Value | undefined
  /** How it's written, and what's written read back. */
  write: (value: Value) => string
  read: (text: string) => Read<Value>
  onChange: (value: Value | undefined) => void
}

/**
 * A field for a figure. It shows what's typed for as long as someone types, and writes it properly afterwards; what
 * can't be read stays there, marked, and keeps its form from being saved.
 */
export function FigureInput<Value>({ value, write, read, onChange, ...input }: Typed<Value>) {
  const { t } = useWords()
  const written = value === undefined ? '' : write(value)
  const [typed, setTyped] = useState<string>()
  const field = useRef<HTMLInputElement>(null)
  const isWrong = typed !== undefined && read(typed) === 'wrong'
  useEffect(() => field.current!.setCustomValidity(isWrong ? t.wrong : ''), [isWrong, t])
  return (
    <input
      type="text"
      inputMode="decimal"
      autoComplete="off"
      {...input}
      ref={field}
      className={`input ${input.className ?? ''}`}
      value={typed ?? written}
      aria-invalid={isWrong || undefined}
      onFocus={(event) => {
        event.target.select()
        input.onFocus?.(event)
      }}
      onChange={({ target }) => {
        setTyped(target.value)
        const now = read(target.value)
        if (now !== 'wrong') onChange(now.value)
      }}
      onBlur={(event) => {
        if (!isWrong) setTyped(undefined)
        input.onBlur?.(event)
      }}
    />
  )
}

/** As many lines as its text has. */
export function Notes({ value, onChange, ...area }: ComponentProps<'textarea'> & { value: string }) {
  return (
    <span className="notes" data-text={`${value} `}>
      <textarea rows={1} {...area} className="input" value={value} onChange={onChange} />
    </span>
  )
}

/** A few to choose from, each with what it means. */
export function Choices<Value extends string>(props: {
  label: string
  value: Value
  options: { value: Value; label: string; hint?: string }[]
  onChange: (value: Value) => void
}) {
  return (
    <fieldset className="choices">
      <legend>{props.label}</legend>
      {props.options.map((option) => (
        <label key={option.value}>
          <input
            type="radio"
            name={props.label}
            checked={option.value === props.value}
            onChange={() => props.onChange(option.value)}
          />
          <span>
            <b>{option.label}</b>
            {option.hint && <small>{option.hint}</small>}
          </span>
        </label>
      ))}
    </fieldset>
  )
}

/** On or off. */
export function Switch(props: { label: string; hint?: string; isOn: boolean; onChange: (isOn: boolean) => void }) {
  return (
    <label className="switch">
      <span>
        {props.label}
        {props.hint && <small>{props.hint}</small>}
      </span>
      <input
        type="checkbox"
        role="switch"
        checked={props.isOn}
        onChange={(event) => props.onChange(event.target.checked)}
      />
    </label>
  )
}
