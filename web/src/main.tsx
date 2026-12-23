import { StrictMode, useEffect, useMemo, useState } from 'react'
import { createRoot } from 'react-dom/client'
import type { Source } from './data/source'
import type { Status } from './data/types'
import { keep, kept } from './kept'
import { chosenLook, wear } from './look'
import { Body } from './pages/Body'
import { Exercises } from './pages/Exercises'
import { History } from './pages/History'
import { Overview } from './pages/Overview'
import { Progress } from './pages/Progress'
import { Routines } from './pages/Routines'
import { Server } from './pages/Server'
import { parse, useHash } from './router'
import './styles/base.css'
import './styles/shell.css'
import './styles/parts.css'
import './styles/charts.css'
import './styles/pages.css'
import './styles/forms.css'
import './styles/server.css'
import { type Language, LANGUAGES, Words, WordsProvider } from './texts'
import { HandsProvider } from './ui/Hands'
import { Loading, Lost, Unlucky } from './ui/Lost'
import { Shell } from './ui/Shell'

function firstLanguage(): Language {
  const chosen = kept('language')
  if (chosen === 'en' || chosen === 'de') return chosen
  return navigator.language.startsWith('de') ? 'de' : 'en'
}

const LOOK_EVERY = 20_000

/** How things stand, looked up again and again while someone's looking. */
function useStatus(source: Source) {
  const [status, setStatus] = useState<Status>()
  const [isLost, setLost] = useState(false)
  const [tries, setTries] = useState(0)
  useEffect(() => {
    let isOver = false
    const look = () => {
      if (document.hidden) return
      source.status().then(
        (now) => {
          if (isOver) return
          setStatus(now)
          setLost(false)
        },
        () => {
          if (!isOver) setLost(true)
        },
      )
    }
    look()
    const timer = setInterval(look, LOOK_EVERY)
    document.addEventListener('visibilitychange', look)
    return () => {
      isOver = true
      clearInterval(timer)
      document.removeEventListener('visibilitychange', look)
    }
  }, [source, tries])
  return { status, isLost, again: () => setTries(tries + 1) }
}

function App({ source }: { source: Source }) {
  const route = parse(useHash())
  const [language, setLanguage] = useState(firstLanguage)
  const { status, isLost, again } = useStatus(source)
  /** How often something was changed here. */
  const [changes, setChanges] = useState(0)
  const t = LANGUAGES[language].texts
  // A new state means new answers, and so does a change; until they're here, the pages keep showing what they have.
  const api = useMemo(() => source.training(language), [source, language, status?.state, changes])
  const known = status && [status.now.slice(0, 10), JSON.stringify(status.units), status.weekStartsOn].join(' ')
  const words = useMemo(
    () => status && new Words(language, status.now.slice(0, 10), status.units, status.weekStartsOn),
    // The time goes on, but the words only change with the day, the units or the week.
    [language, known],
  )
  useEffect(() => {
    document.documentElement.lang = language
    document.title = `${route.page === 'server' ? t.server : t.nav[route.page]} · Liora`
  }, [language, t, route.page])
  useEffect(() => {
    window.scrollTo(0, 0)
  }, [route.page, route.id, route.isEditing, route.isNew])

  if (!status || !words) return isLost ? <Lost texts={t} onAgain={again} /> : <Loading texts={t} />
  return (
    <WordsProvider words={words}>
      <HandsProvider
        change={(where, what) => source.change(where, what, language)}
        onChanged={() => setChanges((before) => before + 1)}
      >
        <Shell
          route={route}
          language={language}
          status={status}
          isDemo={source.isDemo}
          isLost={isLost}
          onLanguage={(next) => {
            keep('language', next)
            setLanguage(next)
          }}
        >
          <Unlucky key={route.page} texts={t} api={api} isLost={isLost}>
            {route.page === 'overview' && <Overview api={api} hasPhone={status.phone !== undefined} />}
            {route.page === 'history' && <History api={api} route={route} />}
            {route.page === 'routines' && <Routines api={api} route={route} />}
            {route.page === 'progress' && <Progress api={api} />}
            {route.page === 'exercises' && <Exercises api={api} route={route} />}
            {route.page === 'body' && <Body api={api} />}
            {route.page === 'server' && <Server api={api} now={status.now} isDemo={source.isDemo} />}
          </Unlucky>
        </Shell>
      </HandsProvider>
    </WordsProvider>
  )
}

// The made-up training stays out of what the server carries: that condition is decided while building.
const source: Source =
  import.meta.env.MODE === 'demo' ? (await import('./data/demo/api')).demo : (await import('./data/server')).server

wear(chosenLook())
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App source={source} />
  </StrictMode>,
)
