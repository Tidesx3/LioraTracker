import { useSyncExternalStore } from 'react'

// Pages live behind the #, so one file serves them all: #history/w168 is the page "history" with that workout open.

export const PAGES = ['overview', 'history', 'progress', 'exercises', 'body'] as const
export type Page = (typeof PAGES)[number]

export interface Route {
  page: Page
  id?: string
}

const subscribe = (changed: () => void) => {
  window.addEventListener('hashchange', changed)
  return () => window.removeEventListener('hashchange', changed)
}

export function parse(hash: string): Route {
  const [page, id] = hash.replace(/^#\/?/, '').split('/')
  const known = PAGES.find((name) => name === page)
  return known ? { page: known, id: id ? decodeURIComponent(id) : undefined } : { page: 'overview' }
}

export const link = (page: Page, id?: string): string => (id ? `#${page}/${encodeURIComponent(id)}` : `#${page}`)

export function useRoute(): Route {
  return parse(useSyncExternalStore(subscribe, () => window.location.hash))
}
