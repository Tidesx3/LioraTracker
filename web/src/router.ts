import { useEffect, useSyncExternalStore } from 'react'

// Pages live behind the #, so one file serves them all: #history/w168 is the page "history" with that workout open,
// #history/w168/edit corrects it, #history/new adds one, and #history/new/r3 adds one from that routine.

/** The pages that are in the bar. */
export const PAGES = ['overview', 'history', 'routines', 'progress', 'exercises', 'body'] as const
const ALL = [...PAGES, 'server'] as const
export type Page = (typeof ALL)[number]

export interface Route {
  page: Page
  id?: string
  isEditing?: boolean
  /** A new one, and what it starts from. */
  isNew?: boolean
  from?: string
}

export function parse(hash: string): Route {
  const [name, ...rest] = hash.replace(/^#\/?/, '').split('/')
  const page = ALL.find((one) => one === name)
  if (!page) return { page: 'overview' }
  const [id, more] = rest.map(decodeURIComponent)
  if (id === 'new') return { page, isNew: true, from: more || undefined }
  return { page, id: id || undefined, isEditing: id !== undefined && more === 'edit' }
}

const path = (...parts: (string | undefined)[]) =>
  `#${parts
    .filter((part) => part !== undefined)
    .map(encodeURIComponent)
    .join('/')}`
export const link = (page: Page, id?: string): string => path(page, id)
export const editLink = (page: Page, id: string): string => path(page, id, 'edit')
export const newLink = (page: Page, from?: string): string => path(page, 'new', from)

let shown = window.location.hash
/** Where a click led here from: going there again is going back. */
let before: string | undefined
let guard: ((leave: () => void) => void) | undefined
const listeners = new Set<() => void>()

function show(hash: string) {
  shown = hash
  for (const listener of listeners) listener()
}

window.addEventListener('hashchange', () => {
  const wanted = window.location.hash
  if (wanted === shown) return
  if (guard) {
    // It's already in the address: put back what's still on the page, and ask.
    history.pushState(null, '', shown || '#')
    before = undefined
    guard(() => {
      guard = undefined
      window.location.hash = wanted
    })
    return
  }
  before = shown
  show(wanted)
})

/** Goes to [hash] in place of the page that's open, which there's no way back to: a form that was saved. */
export function moveOn(hash: string) {
  guard = undefined
  if (hash === before) return history.back()
  if (hash === shown) return
  history.replaceState(null, '', hash)
  show(hash)
}

/** Goes to [hash], back when that's where this page was opened from. */
export function goTo(hash: string) {
  if (hash === before) history.back()
  else window.location.hash = hash
}

/** While [isOn], whoever wants to leave the page is [ask]ed first. */
export function useLeavingGuard(isOn: boolean, ask: (leave: () => void) => void) {
  useEffect(() => {
    if (!isOn) return
    guard = ask
    // Closing the tab asks too, in the browser's own words.
    const stay = (event: BeforeUnloadEvent) => event.preventDefault()
    window.addEventListener('beforeunload', stay)
    return () => {
      guard = undefined
      window.removeEventListener('beforeunload', stay)
    }
    // [ask] is another function each time, but asks the same.
  }, [isOn])
}

const subscribe = (changed: () => void) => {
  listeners.add(changed)
  return () => listeners.delete(changed)
}

export const useHash = () => useSyncExternalStore(subscribe, () => shown)
