import { type ReactNode, useState } from 'react'
import type { Status } from '../data/types'
import { chosenLook, type Look, wear } from '../look'
import { link, type Page, PAGES } from '../router'
import { LANGUAGES, type Language, useWords } from '../texts'
import { Icon, type IconName } from './Icon'
import logo from '../../../app/android/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png'

const ICONS: Record<Page, IconName> = {
  overview: 'today',
  history: 'history',
  progress: 'monitoring',
  exercises: 'menu_book',
  body: 'monitor_weight',
}

/** The pages around what's open: a sidebar of glass on a computer, a floating bar on a phone. */
export function Shell(props: {
  page: Page
  language: Language
  onLanguage: (language: Language) => void
  status: Status
  isDemo: boolean
  /** The server stopped answering: what's shown may be old. */
  isLost: boolean
  children: ReactNode
}) {
  const { t } = useWords()
  return (
    <div className="shell">
      <nav className="chrome" aria-label={t.nav.label}>
        <a className="brand" href={link('overview')}>
          <span className="logo">
            <img src={logo} alt="" />
          </span>
          Liora
        </a>
        <ul style={{ '--at': PAGES.indexOf(props.page) } as React.CSSProperties}>
          {PAGES.map((page) => (
            <li key={page}>
              <a href={link(page)} aria-current={page === props.page ? 'page' : undefined}>
                <Icon name={ICONS[page]} />
                <span>{t.nav[page]}</span>
              </a>
            </li>
          ))}
        </ul>
        <div className="chrome-foot">
          <Server status={props.status} isDemo={props.isDemo} />
          <Preferences language={props.language} onLanguage={props.onLanguage} />
        </div>
      </nav>
      <main key={props.page}>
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
function Server({ status, isDemo }: { status: Status; isDemo: boolean }) {
  const { t, ago } = useWords()
  if (isDemo) {
    return (
      <p className="server">
        <Icon name="dns" size={20} />
        <span>
          {t.server}
          <small>{t.demo}</small>
        </span>
      </p>
    )
  }
  const { phone, needsYou } = status
  const text = needsYou ? t.needsYou : phone ? t.synced(ago(phone.seen, status.now)) : t.noPhone
  return (
    <a className={`server ${needsYou ? 'needs-you' : ''}`} href="/server" title={t.toServer}>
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
