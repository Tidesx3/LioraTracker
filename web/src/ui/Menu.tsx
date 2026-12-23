import { type KeyboardEvent, type ReactNode, useEffect, useId, useRef, useState } from 'react'
import { Icon, type IconName } from './Icon'

export interface MenuItem {
  icon: IconName
  label: string
  onPick: () => void
  isDangerous?: boolean
}

const GAP = 6

/** What there is to do with something, behind its button. The browser keeps it above everything, dialogs too. */
export function Menu(props: {
  label: string
  items: (MenuItem | false | undefined)[]
  icon?: IconName
  className?: string
  children?: ReactNode
}) {
  const id = useId()
  const button = useRef<HTMLButtonElement>(null)
  const list = useRef<HTMLDivElement>(null)
  const [isOpen, setOpen] = useState(false)
  const items = props.items.filter((item): item is MenuItem => Boolean(item))

  const open = () => {
    const [menu, from] = [list.current!, button.current!.getBoundingClientRect()]
    menu.showPopover()
    // Under its button, or over it where there's no room, and never past the edge.
    const { width, height } = menu.getBoundingClientRect()
    const isBelow = from.bottom + GAP + height < window.innerHeight || from.top - GAP - height < 0
    menu.style.top = `${isBelow ? from.bottom + GAP : from.top - GAP - height}px`
    menu.style.left = `${Math.max(GAP, Math.min(from.right - width, window.innerWidth - width - GAP))}px`
    menu.querySelector('button')?.focus()
  }
  const close = () => list.current?.hidePopover()
  // It wouldn't move along with its button.
  useEffect(() => {
    if (!isOpen) return
    window.addEventListener('scroll', close, true)
    return () => window.removeEventListener('scroll', close, true)
  }, [isOpen])
  const onKeyDown = (event: KeyboardEvent) => {
    const all = [...list.current!.querySelectorAll('button')]
    const at = all.indexOf(document.activeElement as HTMLButtonElement)
    const next = { ArrowDown: at + 1, ArrowUp: at - 1, Home: 0, End: all.length - 1 }[event.key]
    if (next === undefined) {
      if (event.key === 'Tab') close()
      return
    }
    event.preventDefault()
    all.at(next % all.length)?.focus()
  }
  if (items.length === 0) return null
  return (
    <>
      <button
        ref={button}
        type="button"
        className={props.className ?? 'round'}
        aria-label={props.children ? undefined : props.label}
        title={props.children ? undefined : props.label}
        aria-haspopup="menu"
        aria-expanded={isOpen}
        aria-controls={id}
        onClick={(event) => {
          event.preventDefault()
          if (isOpen) close()
          else open()
        }}
        // The menu's own, so that pressing it doesn't count as pressing beside the menu, which would close it first.
        popoverTarget={id}
      >
        {props.children ?? <Icon name={props.icon ?? 'more_vert'} />}
      </button>
      <div
        ref={list}
        id={id}
        popover="auto"
        role="menu"
        aria-label={props.label}
        className="menu"
        onToggle={(event) => setOpen(event.newState === 'open')}
        onKeyDown={onKeyDown}
      >
        {items.map((item) => (
          <button
            key={item.label}
            type="button"
            role="menuitem"
            className={item.isDangerous ? 'is-dangerous' : ''}
            onClick={() => {
              close()
              item.onPick()
            }}
          >
            <Icon name={item.icon} size={20} />
            {item.label}
          </button>
        ))}
      </div>
    </>
  )
}
