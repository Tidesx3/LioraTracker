import { useMemo, useState } from 'react'
import { LineChart } from '../charts/LineChart'
import { plusDays } from '../data/days'
import { type Api, type ExerciseInList, type ExercisePage, type Metric, MUSCLES, type Muscle } from '../data/types'
import { link } from '../router'
import { useWords } from '../texts'
import { Icon } from '../ui/Icon'
import { Chip, Empty, Figure, LetterTile, Pane, Segments, useAnswer } from '../ui/parts'

export function Exercises({ api, id }: { api: Api; id?: string }) {
  const { t } = useWords()
  const exercises = useAnswer(api, (api) => api.exercises())?.answer
  // Beside the list, the exercise trained most stands open.
  const most = exercises?.reduce((best, one) => (one.sessions > best.sessions ? one : best))
  const openId = id ?? (most?.sessions ? most.id : undefined)
  const asked = useAnswer(api, async (api) => (openId ? api.exercise(openId) : undefined), openId)
  const exercise = asked?.answer
  if (!exercises) return null
  return (
    <div className={`two-panes ${id ? 'has-detail' : ''}`}>
      <div className="list-pane">
        <header className="page-head">
          <h1>{t.exercises.title}</h1>
        </header>
        <Library exercises={exercises} openId={openId} />
      </div>
      <div className="detail-pane">
        {exercise ? (
          <Detail key={exercise.id} exercise={exercise} />
        ) : id ? (
          asked && (
            <Empty icon="menu_book" title={t.exercises.gone}>
              <a className="tonal" href={link('exercises')}>
                {t.all}
              </a>
            </Empty>
          )
        ) : (
          <Empty icon="menu_book" title={t.exercises.pick} body={t.exercises.pickBody} />
        )}
      </div>
    </div>
  )
}

/** Without accents and in small letters, so "bankdrucken" finds "Bankdrücken". */
const plain = (text: string) => text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase()

function Library({ exercises, openId }: { exercises: ExerciseInList[]; openId?: string }) {
  const { t, language, recentDayInside } = useWords()
  const [text, setText] = useState('')
  const [which, setWhich] = useState<'trained' | 'all'>(() =>
    exercises.some((one) => one.sessions > 0) ? 'trained' : 'all',
  )
  const [muscle, setMuscle] = useState<Muscle | ''>('')
  const found = useMemo(() => {
    const words = plain(text).split(/\s+/).filter(Boolean)
    return (
      exercises
        // Looking for a name looks through all of them, the trained ones first.
        .filter((one) => which === 'all' || one.sessions > 0 || words.length > 0)
        .filter((one) => !muscle || one.primary.includes(muscle))
        .filter((one) => {
          const names = [one.name, ...one.also].map(plain)
          return words.every((word) => names.some((name) => name.includes(word)))
        })
        .sort(
          (a, b) =>
            (words.length > 0 ? Number(b.sessions > 0) - Number(a.sessions > 0) : 0) ||
            a.name.localeCompare(b.name, language),
        )
    )
  }, [exercises, text, which, muscle, language])
  return (
    <>
      <div className="filters">
        <label className="search">
          <Icon name="search" />
          <input
            type="search"
            placeholder={t.exercises.search}
            aria-label={t.exercises.search}
            value={text}
            onChange={(event) => setText(event.target.value)}
          />
        </label>
        <Segments
          label={t.exercises.title}
          value={which}
          onChange={setWhich}
          options={[
            { value: 'trained', label: t.exercises.trained },
            { value: 'all', label: t.exercises.all },
          ]}
        />
        <select
          aria-label={t.exercises.anyMuscle}
          value={muscle}
          onChange={(event) => setMuscle(event.target.value as Muscle | '')}
        >
          <option value="">{t.exercises.anyMuscle}</option>
          {MUSCLES.map((one) => (
            <option key={one} value={one}>
              {t.muscle[one]}
            </option>
          ))}
        </select>
      </div>
      <Pane className="library">
        {found.length === 0 ? (
          <Empty icon="search" title={t.exercises.none} body={t.exercises.noneBody} />
        ) : (
          <ul className="rows">
            {found.map((one) => (
              <li key={one.id}>
                <a
                  className={`row ${one.id === openId ? 'is-selected' : ''}`}
                  href={link('exercises', one.id)}
                  aria-current={one.id === openId || undefined}
                >
                  <LetterTile name={one.name} />
                  <span className="row-text">
                    <b>{one.name}</b>
                    <small>
                      {[
                        one.primary[0] && t.muscle[one.primary[0]],
                        one.lastDone
                          ? `${t.sessions(one.sessions)}, ${recentDayInside(one.lastDone)}`
                          : t.exercises.never,
                      ]
                        .filter(Boolean)
                        .join(' · ')}
                    </small>
                  </span>
                </a>
              </li>
            ))}
          </ul>
        )}
      </Pane>
    </>
  )
}

const RANGES = { quarter: 91, half: 182, all: Infinity }

function Detail({ exercise }: { exercise: ExercisePage }) {
  const words = useWords()
  const { t } = words
  return (
    <article className="detail">
      <header className="page-head">
        <a className="round only-narrow" href={link('exercises')} aria-label={t.back}>
          <Icon name="arrow_back" />
        </a>
        <h1>{exercise.name}</h1>
        <p className="chips">
          <Chip>{t.equipment[exercise.equipment]}</Chip>
          {exercise.primary.map((muscle) => (
            <Chip key={muscle} tone="accent">
              {t.muscle[muscle]}
            </Chip>
          ))}
          {exercise.secondary.map((muscle) => (
            <Chip key={muscle}>{t.muscle[muscle]}</Chip>
          ))}
          {exercise.stalledWeeks !== undefined && (
            <Chip tone="warm">{t.overview.stalledFor(exercise.stalledWeeks)}</Chip>
          )}
        </p>
      </header>
      {exercise.sessions.length === 0 ? (
        <Pane>
          <Empty icon="monitoring" title={t.exercises.noSessions} body={t.exercises.noSessionsBody} />
        </Pane>
      ) : (
        <>
          {exercise.metrics.length > 0 && <Curves exercise={exercise} />}
          {exercise.note && (
            <Pane className="pane-note" title={t.exercises.note}>
              <p>{exercise.note}</p>
            </Pane>
          )}
          <div className="side-by-side">
            {exercise.records.length > 0 && (
              <Pane title={t.exercises.records}>
                <ul className="rows">
                  {exercise.records.map((record) => (
                    <li key={record.kind} className="row">
                      <LetterTile name="" isRecord />
                      <span className="row-text">
                        <b>{words.record(record)}</b>
                        <small>{words.recentDay(record.day)}</small>
                      </span>
                      <Figure of={words.metric(record.kind, record.value, exercise.tracking)} />
                    </li>
                  ))}
                </ul>
              </Pane>
            )}
            {exercise.repMaxes.length > 0 && (
              <Pane title={t.exercises.repMaxes}>
                <ul className="maxes">
                  {exercise.repMaxes.map(({ reps, weight, day }) => (
                    <li key={reps} title={words.recentDay(day)}>
                      <small>
                        {reps} {t.reps(reps)}
                      </small>
                      <Figure of={words.weight(weight)} />
                    </li>
                  ))}
                </ul>
              </Pane>
            )}
          </div>
          <Sessions exercise={exercise} />
        </>
      )}
    </article>
  )
}

/** One of its curves over time. */
function Curves({ exercise }: { exercise: ExercisePage }) {
  const words = useWords()
  const { t } = words
  const { tracking } = exercise
  const [chosen, setChosen] = useState<Metric>()
  const [range, setRange] = useState<keyof typeof RANGES>('all')
  const curve = exercise.metrics.find((one) => one.metric === chosen) ?? exercise.metrics[0]!
  const { metric } = curve
  const since = RANGES[range] === Infinity ? '' : plusDays(words.today, -RANGES[range])
  const points = words.allShown(
    metric,
    curve.points.filter((point) => point.day >= since),
    tracking,
  )
  const values = points.map((point) => point.value)
  const isLessBetter = metric === 'best_pace' || metric === 'least_assistance'
  const byDay = new Map(exercise.sessions.map((session) => [session.day, session]))
  return (
    <Pane>
      <div className="controls">
        <Segments
          label={t.progress.trend}
          value={metric}
          onChange={setChosen}
          options={exercise.metrics.map((one) => ({ value: one.metric, label: t.metricShort[one.metric] }))}
        />
        <Segments
          label={t.progress.year}
          value={range}
          onChange={setRange}
          options={(['quarter', 'half', 'all'] as const).map((value) => ({ value, label: t.exercises.range[value] }))}
        />
      </div>
      {points.length === 0 ? (
        <Empty icon="monitoring" title={t.exercises.quiet} />
      ) : (
        <LineChart
          key={`${metric} ${range}`}
          label={t.metric[metric]}
          points={points}
          best={isLessBetter ? Math.min(...values) : Math.max(...values)}
          height={300}
          isClock={['best_pace', 'longest_duration', 'total_duration'].includes(metric)}
          value={(value) => words.plain(words.figure(metric, value, tracking))}
          axis={words.axis(metric)}
          about={(point) => {
            const first = byDay.get(point.day)?.sets.find((set) => set.type !== 'warmup')
            return first && words.set(first, tracking)
          }}
        />
      )}
    </Pane>
  )
}

const FIRST_SESSIONS = 8

function Sessions({ exercise }: { exercise: ExercisePage }) {
  const words = useWords()
  const { t } = words
  const [isAll, setAll] = useState(false)
  const shown = isAll ? exercise.sessions : exercise.sessions.slice(0, FIRST_SESSIONS)
  return (
    <Pane title={t.exercises.sessions} aside={<span className="quiet">{t.sessions(exercise.sessions.length)}</span>}>
      <ul className="rows">
        {shown.map((session) => (
          <li key={session.workoutId}>
            <a className="row row-session" href={link('history', session.workoutId)}>
              <span className="row-text">
                <b>{words.recentDay(session.day)}</b>
                <small>{session.workout ?? t.workout}</small>
              </span>
              <span className="session-sets">
                {session.sets
                  .filter((set) => set.type !== 'warmup')
                  .map((set, nth) => (
                    <span key={nth}>{words.set(set, exercise.tracking)}</span>
                  ))}
              </span>
              <span className="session-mark">{session.isRecord && <Icon name="trophy" size={18} />}</span>
            </a>
          </li>
        ))}
      </ul>
      {!isAll && exercise.sessions.length > FIRST_SESSIONS && (
        <button type="button" className="tonal" onClick={() => setAll(true)}>
          {t.progress.showMore(exercise.sessions.length - FIRST_SESSIONS)}
        </button>
      )}
    </Pane>
  )
}
