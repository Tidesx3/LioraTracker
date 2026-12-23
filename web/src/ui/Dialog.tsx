import { type ReactNode, useLayoutEffect, useRef } from 'react'
import { createPortal } from 'react-dom'
import { useWords } from '../texts'
import { RoundButton } from './parts'

/**
 * A solid panel over the page. With [onDone] it's a form, and Enter does what its main button does. A click beside it
 * closes it, unless something typed would be lost with it. What's marked `data-first` has the focus when it opens.
 */
export function Dialog(props: {
  title: string
  onClose: () => void
  onDone?: () => void
  /** Its buttons, the main one last. */
  actions?: ReactNode
  isWide?: boolean
  children: ReactNode
}) {
  const { t } = useWords()
  const dialog = useRef<HTMLDialogElement>(null)
  useLayoutEffect(() => {
    const it = dialog.current!
    it.showModal()
    // Else the browser takes the first thing it finds, the button that closes it.
    const first = it.querySelector<HTMLElement>('[data-first]') ?? it
    first.focus({ preventScroll: true })
    // Closed before it's gone, the page gets its focus back.
    return () => it.close()
  }, [])
  const inside = (
    <>
      <header>
        <h2>{props.title}</h2>
        <RoundButton icon="close" label={t.close} onClick={props.onClose} />
      </header>
      <div className="dialog-body">{props.children}</div>
      {props.actions && <footer>{props.actions}</footer>}
    </>
  )
  // It isn't inside of what opened it, which may be a form itself.
  return createPortal(
    <dialog
      ref={dialog}
      tabIndex={-1}
      className={props.isWide ? 'is-wide' : ''}
      aria-label={props.title}
      onCancel={(event) => {
        event.preventDefault()
        props.onClose()
      }}
      onClose={(event) => {
        // The browser closes it by itself when Escape is pressed again and again.
        if (event.target === dialog.current && !dialog.current.open) props.onClose()
      }}
      onKeyDown={(event) => event.stopPropagation()}
      onPointerDown={(event) => {
        if (event.target === dialog.current && !props.onDone) props.onClose()
      }}
    >
      {props.onDone ? (
        <form
          onSubmit={(event) => {
            event.preventDefault()
            event.stopPropagation()
            props.onDone!()
          }}
        >
          {inside}
        </form>
      ) : (
        <div>{inside}</div>
      )}
    </dialog>,
    document.body,
  )
}

/** Asks before what can't be taken back. */
export function Confirm(props: {
  title: string
  body: string
  yes: string
  no?: string
  isDangerous?: boolean
  onYes: () => void
  onNo: () => void
}) {
  const { t } = useWords()
  return (
    <Dialog
      title={props.title}
      onClose={props.onNo}
      actions={
        <>
          <button type="button" className="plain" onClick={props.onNo}>
            {props.no ?? t.cancel}
          </button>
          <button type="button" className={props.isDangerous ? 'danger' : 'main-action'} onClick={props.onYes}>
            {props.yes}
          </button>
        </>
      }
    >
      <p>{props.body}</p>
    </Dialog>
  )
}
