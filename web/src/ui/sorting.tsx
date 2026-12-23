import { type CSSProperties, type KeyboardEvent, type PointerEvent, useLayoutEffect, useRef, useState } from 'react'
import { moved } from '../data/editing'
import { useWords } from '../texts'
import { Icon } from './Icon'

interface Drag {
  from: number
  to: number
  /** How far it was dragged, once everything is measured. */
  by: number
}

interface Measured {
  /** Where the pointer took hold, on the page. */
  start: number
  /** Where the middle of each was, and how tall it is. */
  middles: number[]
  heights: number[]
}

const EDGE = 90

/** The items in an order that was just chosen, until the server has them in it too. */
export function useOrder<Item extends { id: string }>(items: Item[], save: (ids: string[]) => Promise<unknown>) {
  const known = items.map((item) => item.id).join()
  const [chosen, setChosen] = useState<{ known: string; ids: string[] }>()
  const isWaiting = chosen?.known === known
  const shown = isWaiting ? chosen.ids.map((id) => items.find((item) => item.id === id)!) : items
  const move = async (from: number, to: number) => {
    const ids = moved(shown, from, to).map((item) => item.id)
    setChosen({ known, ids })
    // Not done, they're back where they were.
    if (!(await save(ids))) setChosen(undefined)
  }
  return [shown, move] as const
}

/**
 * A list whose items are put in order by a handle: dragged by it, or moved with the arrow keys. While one is dragged the
 * list wears "is-sorting", which may make its items shorter, so that a long list isn't a long way.
 */
export function useSorting<List extends HTMLElement>(count: number, onMove: (from: number, to: number) => void) {
  const { t } = useWords()
  const list = useRef<List>(null)
  const measured = useRef<Measured>(undefined)
  const pointer = useRef(0)
  const [drag, setDrag] = useState<Drag>()
  const items = () => [...list.current!.children] as HTMLElement[]

  const dragged = drag?.from
  useLayoutEffect(() => {
    if (dragged === undefined) return
    // Everything is short now: bring the one that's held back under the pointer, then see where they all are.
    const boxOf = (item: HTMLElement) => item.getBoundingClientRect()
    const held = boxOf(items()[dragged]!)
    window.scrollBy({ top: held.top + Math.min(held.height, 60) / 2 - pointer.current, behavior: 'instant' })
    const boxes = items().map(boxOf)
    measured.current = {
      start: pointer.current + window.scrollY,
      middles: boxes.map((box) => box.top + box.height / 2 + window.scrollY),
      heights: boxes.map((box) => box.height),
    }
  }, [dragged])

  const follow = (y: number) => {
    const at = measured.current
    if (!at) return
    pointer.current = y
    setDrag((now) => {
      if (!now) return now
      const by = y + window.scrollY - at.start
      const middle = at.middles[now.from]! + by
      const to = at.middles.filter((other, nth) => nth !== now.from && other < middle).length
      return { ...now, by, to }
    })
  }
  const drop = (isWanted: boolean) => {
    if (drag && isWanted && drag.from !== drag.to) onMove(drag.from, drag.to)
    measured.current = undefined
    setDrag(undefined)
  }

  const styleOf = (nth: number): CSSProperties | undefined => {
    const at = measured.current
    if (!drag || !at) return undefined
    const { from, to, by } = drag
    if (nth === from) return { transform: `translateY(${by}px)`, zIndex: 2 }
    // The others make room by as much as the dragged one takes, the gap between two of them included.
    const [one, other] = from < at.middles.length - 1 ? [from, from + 1] : [from - 1, from]
    const gap = at.middles[other]! - at.middles[one]! - (at.heights[one]! + at.heights[other]!) / 2
    const room = at.heights[from]! + gap
    const shift = nth > from && nth <= to ? -room : nth < from && nth >= to ? room : 0
    return { transform: `translateY(${shift}px)` }
  }

  const handle = (nth: number, name: string) => (
    <button
      type="button"
      className="handle"
      aria-label={t.edit.move(name, nth + 1, count)}
      title={t.edit.moveHint}
      onPointerDown={(event: PointerEvent<HTMLButtonElement>) => {
        if (event.button !== 0 || count < 2) return
        event.currentTarget.setPointerCapture(event.pointerId)
        pointer.current = event.clientY
        setDrag({ from: nth, to: nth, by: 0 })
      }}
      onPointerMove={(event) => {
        if (!drag) return
        if (event.clientY < EDGE) window.scrollBy(0, -10)
        else if (event.clientY > window.innerHeight - EDGE) window.scrollBy(0, 10)
        follow(event.clientY)
      }}
      onPointerUp={() => drop(true)}
      onPointerCancel={() => drop(false)}
      onKeyDown={(event: KeyboardEvent<HTMLButtonElement>) => {
        const to = nth + ({ ArrowUp: -1, ArrowDown: 1 }[event.key] ?? 0)
        if (to === nth) return
        event.preventDefault()
        if (to < 0 || to >= count) return
        onMove(nth, to)
        // The handle goes along with what it moved, and the focus with it.
        const { currentTarget } = event
        requestAnimationFrame(() => currentTarget.focus())
      }}
    >
      <Icon name="drag_indicator" size={20} />
    </button>
  )
  const nameOf = (nth: number) => (drag?.from === nth ? 'is-dragged' : '')
  return { list, isSorting: drag !== undefined, handle, styleOf, nameOf }
}
