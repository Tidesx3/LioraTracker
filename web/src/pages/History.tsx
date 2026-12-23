import { Fragment, useEffect, useMemo, useState } from 'react'
import { monthOf, plusDays, plusMonths, weekStart } from '../data/days'
import type { Api, ExerciseLogged, SetDone, SetLogged, Tracking, Workout, WorkoutBrief } from '../data/types'
import { link } from '../router'
import { useWords } from '../texts'
import { BodyFigure } from '../ui/BodyFigure'
import { Icon } from '../ui/Icon'
import { MuscleBars } from '../ui/MuscleBars'
import { Chip, Empty, LetterTile, Pane, RoundButton, Stat, useAnswer } from '../ui/parts'
import { WorkoutRow } from './Overview'

export function History({ api, id }: { api: Api; id?: string }) {
  const { t, today } = useWords()
  const workouts = useAnswer(api, (api) => api.history())?.answer
  // Beside its list, a page is never empty: the latest workout stands open.
  const openId = id ?? workouts?.[0]?.id
  const workout = useAnswer(api, async (api) => (openId ? api.workout(openId) : undefined), openId)
  const openDay = workouts?.find((one) => one.id === openId)?.start
  const [month, setMonth] = useState<string>()
  useEffect(() => setMonth(undefined), [openId])
  if (!workouts) return null
  if (workouts.length === 0) {
    return (
      <div>
        <header className="page-head">
          <h1>{t.history.title}</h1>
        </header>
        <Pane className="pane-roomy">
          <Empty icon="history" title={t.history.none} body={t.history.noneBody} />
        </Pane>
      </div>
    )
  }
  const shown = month ?? monthOf(openDay ?? today)
  return (
    <div className={`two-panes ${id ? 'has-detail' : ''}`}>
      <div className="list-pane">
        <header className="page-head">
          <h1>{t.history.title}</h1>
        </header>
        <Month workouts={workouts} month={shown} openId={openId} onMonth={setMonth} />
      </div>
      <div className="detail-pane">
        {workout?.answer ? (
          <WorkoutPage workout={workout.answer} />
        ) : (
          workout && (
            <Empty icon="history" title={t.history.gone}>
              <a className="tonal" href={link('history')}>
                {t.all}
              </a>
            </Empty>
          )
        )}
      </div>
    </div>
  )
}

/** A month: its days, then its workouts. */
function Month(props: { workouts: WorkoutBrief[]; month: string; openId?: string; onMonth: (month: string) => void }) {
  const { t, date, today, weekStartsOn } = useWords()
  const { month } = props
  const ofMonth = useMemo(() => props.workouts.filter((one) => monthOf(one.start) === month), [props.workouts, month])
  const first = weekStart(`${month}-01`, weekStartsOn)
  const next = `${plusMonths(month, 1)}-01`
  const days: string[] = []
  for (let day = first; day < next || days.length % 7 !== 0; day = plusDays(day, 1)) days.push(day)
  const oldest = monthOf(props.workouts.at(-1)?.start ?? today)
  return (
    <>
      <Pane className="calendar" label={t.history.calendar}>
        <header className="stepper">
          <RoundButton
            icon="chevron_left"
            label={t.history.previousMonth}
            disabled={month <= oldest}
            onClick={() => props.onMonth(plusMonths(month, -1))}
          />
          <h2>{date(`${month}-01`, { month: 'long', year: 'numeric' })}</h2>
          <RoundButton
            icon="chevron_right"
            label={t.history.nextMonth}
            disabled={month >= monthOf(today)}
            onClick={() => props.onMonth(plusMonths(month, 1))}
          />
        </header>
        <div className="calendar-days">
          {days.slice(0, 7).map((day) => (
            <small key={day}>{date(day, { weekday: 'short' }).slice(0, 2)}</small>
          ))}
          {days.map((day) => {
            const onDay = ofMonth.filter((one) => one.start.startsWith(day)).reverse()
            const open = onDay.findIndex((one) => one.id === props.openId)
            // On a day with two of them, another click goes on to the other.
            const workout = onDay[(open + 1) % onDay.length]
            const className = [
              'date',
              monthOf(day) !== month && 'is-outside',
              day === today && 'is-today',
              workout && 'is-done',
              onDay.length > 1 && 'is-double',
              open >= 0 && 'is-selected',
            ]
              .filter(Boolean)
              .join(' ')
            const number = Number(day.slice(8))
            return workout ? (
              <a
                key={day}
                className={className}
                href={link('history', workout.id)}
                aria-label={`${number}, ${onDay.map((one) => one.name ?? t.workout).join(', ')}`}
              >
                {number}
              </a>
            ) : (
              <span key={day} className={className}>
                {number}
              </span>
            )
          })}
        </div>
      </Pane>
      <Pane title={t.workouts(ofMonth.length)}>
        {ofMonth.length === 0 ? (
          <p>{t.history.quiet}</p>
        ) : (
          <ul className="rows">
            {ofMonth.map((workout) => (
              <li key={workout.id}>
                <WorkoutRow workout={workout} isSelected={workout.id === props.openId} />
              </li>
            ))}
          </ul>
        )}
      </Pane>
    </>
  )
}

function WorkoutPage({ workout }: { workout: Workout }) {
  const words = useWords()
  const { t } = words
  const { brief } = workout
  const change = workout.volumeBefore ? brief.volume / workout.volumeBefore - 1 : undefined
  return (
    <article className="detail" key={brief.id}>
      <header className="page-head">
        <a className="round only-narrow" href={link('history')} aria-label={t.back}>
          <Icon name="arrow_back" />
        </a>
        <h1>{brief.name ?? t.workout}</h1>
        <p>
          {words.fullDay(brief.start)} · {words.time(brief.start)}
        </p>
      </header>
      <Pane>
        <dl className="stats">
          <Stat label={t.stat.duration} value={words.duration(brief.minutes)} />
          <Stat
            label={t.stat.volume}
            value={words.volume(brief.volume)}
            below={change !== undefined && t.history.volumeChange(words.share(change))}
          />
          <Stat label={t.stat.sets} value={[words.rounded(brief.sets), '']} />
          {brief.records > 0 && (
            <div className="stat stat-record">
              <dt>{t.stat.records}</dt>
              <dd>
                <span className="figure">{brief.records}</span>
                <Icon name="trophy" size={22} />
              </dd>
            </div>
          )}
        </dl>
        {workout.notes && <p className="note">{workout.notes}</p>}
      </Pane>
      <Pane className="logged" title={t.exercises.title} aside={<small>{t.history.below}</small>}>
        {workout.exercises.map((exercise, nth) => (
          <Logged key={nth} exercise={exercise} />
        ))}
      </Pane>
      {Object.keys(workout.muscles).length > 0 && (
        <Pane title={t.history.worked}>
          <div className="muscles">
            <BodyFigure sets={workout.muscles} />
            <MuscleBars sets={workout.muscles} limit={8} />
          </div>
        </Pane>
      )}
    </article>
  )
}

/** An exercise in one row: its sets side by side, each over what it was last time. */
function Logged({ exercise }: { exercise: ExerciseLogged }) {
  const { t, set: asText, setParts, record: named } = useWords()
  const { tracking } = exercise
  const warmups = exercise.sets.filter((set) => set.done.type === 'warmup')
  const worked = exercise.sets.filter((set) => set.done.type !== 'warmup')
  return (
    <section className="logged-exercise">
      <LetterTile name={exercise.name} />
      <div className="row-text">
        <h3>
          <a href={link('exercises', exercise.id)}>{exercise.name}</a>
        </h3>
        {exercise.superset && (
          <span className="chips">
            <Chip tone="accent">{t.history.superset(exercise.superset)}</Chip>
          </span>
        )}
        {warmups.length > 0 && (
          <small>
            {t.history.warmup}: {warmups.map((set) => asText(set.done, tracking)).join(', ')}
          </small>
        )}
        {exercise.note && <small>{exercise.note}</small>}
      </div>
      <ol
        className={`sets ${setParts(worked[0]?.done ?? { type: 'normal' }, tracking).between === '·' ? 'is-long' : ''}`}
      >
        {worked.map((set, nth) => (
          <li key={nth} className={`set ${set.records.length > 0 ? 'is-record' : ''}`}>
            <small>
              <SetName set={set.done} nth={nth + 1} />
              {set.records.length > 0 && (
                <span title={set.records.map(named).join(', ')}>
                  <Icon name="trophy" size={16} />
                  <span className="sr-only">{set.records.map(named).join(', ')}</span>
                </span>
              )}
            </small>
            <SetFigure set={set.done} tracking={tracking} />
            <LastTime set={set} tracking={tracking} />
          </li>
        ))}
      </ol>
    </section>
  )
}

/** "Set 2", or what was special about it, and how hard it was: "@8.5", as lifters write an RPE. */
function SetName({ set, nth }: { set: SetDone; nth: number }) {
  const { t, number } = useWords()
  const name = set.type === 'drop' ? t.history.drop : set.type === 'failure' ? t.history.failure : t.history.set(nth)
  return (
    <span>
      {name}
      {set.rpe !== undefined && <abbr title={t.history.rpe(number(set.rpe))}>@{number(set.rpe)}</abbr>}
    </span>
  )
}

const SetFigure = ({ set, tracking }: { set: SetDone; tracking: Tracking }) => (
  <b>
    <SetText set={set} tracking={tracking} />
  </b>
)

function SetText({ set, tracking }: { set: SetDone; tracking: Tracking }) {
  const { setParts } = useWords()
  const { parts, between } = setParts(set, tracking)
  if (parts.length === 0) return '–'
  return (
    <span>
      {parts.map(([figure, unit], nth) => (
        <Fragment key={nth}>
          {nth > 0 && <i>{between}</i>}
          {figure}
          {/* A load and its reps go without: that's what every set here says. */}
          {unit && !(parts.length > 1 && between === '×') && <small> {unit}</small>}
        </Fragment>
      ))}
    </span>
  )
}

function LastTime({ set, tracking }: { set: SetLogged; tracking: Tracking }) {
  const { t } = useWords()
  if (!set.before) return null
  const isBetter = set.versus === 'ahead'
  return (
    <small className={isBetter ? 'is-better' : ''} title={isBetter ? t.history.better : undefined}>
      {isBetter && <Icon name="trending_up" size={14} />}
      <span className="sr-only">{t.history.lastTime}: </span>
      <SetText set={set.before} tracking={tracking} />
    </small>
  )
}
