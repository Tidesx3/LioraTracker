import { type ReactNode, useState } from 'react'
import type { Status } from '../data/types'
import { chosenLook, type Look, wear } from '../look'
import { link, PAGES, type Route } from '../router'
import { LANGUAGES, type Language, useWords } from '../texts'
import { Icon, type IconName } from './Icon'
import logo from '../../../app/android/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png'

const ICONS: Record<(typeof PAGES)[number], IconName> = {
  overview: 'today',
  history: 'history',
  routines: 'fitness_center',
  progress: 'monitoring',
  exercises: 'menu_book',
  body: 'monitor_weight',
}

/** The pages around what's open: a sidebar of glass on a computer, a floating bar on a phone. */
export function Shell(props: {
  route: Route
  language: Language
  onLanguage: (language: Language) => void
  status: Status
  isDemo: boolean
  /** The server stopped answering: what's shown may be old. */
  isLost: boolean
  children: ReactNode
}) {
  const { t } = useWords()
  const { page: open, isEditing, isNew } = props.route
  const at = PAGES.findIndex((page) => page === open)
  return (
    <div className={`shell ${isEditing || isNew ? 'is-editing' : ''}`}>
      <nav className="chrome" aria-label={t.nav.label}>
        <a className="brand" href={link('overview')}>
          <span className="logo">
            <img src={logo} alt="" />
          </span>
          Liora
        </a>
        <ul className={at < 0 ? 'is-elsewhere' : ''} style={{ '--at': Math.max(0, at) } as React.CSSProperties}>
          {PAGES.map((page) => (
            <li key={page}>
              <a href={link(page)} aria-current={page === open ? 'page' : undefined} title={t.nav[page]}>
                <Icon name={ICONS[page]} />
                <span>{t.nav[page]}</span>
              </a>
            </li>
          ))}
        </ul>
        <div className="chrome-foot">
          <Server status={props.status} isDemo={props.isDemo} isOpen={open === 'server'} />
          <Preferences language={props.language} onLanguage={props.onLanguage} />
        </div>
      </nav>
      <main key={open}>
        {props.isLost && (
          <p className="lost" role="status">
            <Icon name="warning" size={20} />
            {t.lost}
          </p>
        )}
        {props.children}
      </main>
    </div>
  )
}

/** The way to the server's own page, where phones, agents and backups are. */
function Server({ status, isDemo, isOpen }: { status: Status; isDemo: boolean; isOpen: boolean }) {
  const { t, ago } = useWords()
  const { phone, needsYou } = status
  const text = isDemo ? t.demo : needsYou ? t.needsYou : phone ? t.synced(ago(phone.seen, status.now)) : t.noPhone
  return (
    <a
      className={`server ${needsYou ? 'needs-you' : ''}`}
      href={link('server')}
      title={t.toServer}
      aria-current={isOpen ? 'page' : undefined}
    >
      <Icon name={needsYou ? 'warning' : 'dns'} size={20} />
      <span>
        {t.server}
        <small>{text}</small>
      </span>
      <Icon name="chevron_right" size={18} />
    </a>
  )
}

function Preferences({ language, onLanguage }: { language: Language; onLanguage: (language: Language) => void }) {
  const { t } = useWords()
  const [look, setLook] = useState(chosenLook)
  const choose = (next: Look) => {
    wear(next)
    setLook(next)
  }
  return (
    <div className="preferences">
      <select aria-label={t.theme.label} value={look} onChange={(event) => choose(event.target.value as Look)}>
        <option value="auto">{t.theme.auto}</option>
        <option value="light">{t.theme.light}</option>
        <option value="dark">{t.theme.dark}</option>
      </select>
      <select aria-label={t.language} value={language} onChange={(event) => onLanguage(event.target.value as Language)}>
        {Object.entries(LANGUAGES).map(([key, { name }]) => (
          <option key={key} value={key}>
            {name}
          </option>
        ))}
      </select>
    </div>
  )
}
