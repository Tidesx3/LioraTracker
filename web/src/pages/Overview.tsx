import { Sparkline } from '../charts/LineChart'
import { daysBetween, plusDays } from '../data/days'
import type { Api, DayValue, NextUp, Overview as Answer, Planned, WorkoutBrief } from '../data/types'
import { link } from '../router'
import { type Figured, useWords } from '../texts'
import { Barbell } from '../ui/Barbell'
import { BodyFigure, LoadLegend } from '../ui/BodyFigure'
import { Icon } from '../ui/Icon'
import { MuscleBars } from '../ui/MuscleBars'
import { Chip, Empty, ExerciseTile, Figure, LetterTile, Pane, useAnswer } from '../ui/parts'

export function Overview({ api, hasPhone }: { api: Api; hasPhone: boolean }) {
  const { t, fullDay, today } = useWords()
  const overview = useAnswer(api, (api) => api.overview())?.answer
  if (!overview) return null
  const { week } = overview
  if (overview.lately.length === 0) return <NothingYet hasPhone={hasPhone} />
  return (
    <div className="overview">
      <header className="page-head">
        <p>{fullDay(today)}</p>
        <h1>{t.overview.headline(week.days.length, week.goal)}</h1>
      </header>
      <WeekPane overview={overview} />
      {overview.next && <Next next={overview.next} />}
      <Pane className="area-muscles" title={t.overview.muscles} aside={<LoadLegend />}>
        <div className="muscles">
          <BodyFigure sets={week.muscles} />
          <MuscleBars sets={week.muscles} limit={8} />
        </div>
      </Pane>
      {overview.records.length > 0 && <Records overview={overview} />}
      {overview.bodyweight.length > 0 && <Bodyweight days={overview.bodyweight} />}
      <Pane className="area-lately" title={t.overview.lately} aside={<All href={link('history')} />}>
        <ul className="rows">
          {overview.lately.map((workout) => (
            <li key={workout.id}>
              <WorkoutRow workout={workout} />
            </li>
          ))}
        </ul>
      </Pane>
      {overview.stalled.length > 0 && <Stalled overview={overview} />}
    </div>
  )
}

/** Before the first workout: what brings it here. */
function NothingYet({ hasPhone }: { hasPhone: boolean }) {
  const { t, fullDay, today } = useWords()
  return (
    <div>
      <header className="page-head">
        <p>{fullDay(today)}</p>
        <h1>{t.nav.overview}</h1>
      </header>
      <Pane className="pane-roomy">
        <Empty
          icon="fitness_center"
          title={t.overview.none}
          body={hasPhone ? t.overview.noneBody : t.overview.noPhoneBody}
        >
          {!hasPhone && (
            <a className="main-action" href={link('server')}>
              {t.overview.connect}
            </a>
          )}
        </Empty>
      </Pane>
    </div>
  )
}

function All({ href, isShort = false }: { href: string; isShort?: boolean }) {
  const { t } = useWords()
  return (
    <a className="more" href={href} aria-label={t.all}>
      {!isShort && t.all}
      <Icon name="chevron_right" size={18} />
    </a>
  )
}

/** The week as the app shows it: days towards the goal, the streak, and how the week adds up against the last. */
function WeekPane({ overview }: { overview: Answer }) {
  const words = useWords()
  const { t, today } = words
  const { week } = overview
  const done = week.days.length
  const compared: [label: string, now: number, before: number, figure: (value: number) => Figured[]][] = [
    [t.stat.time, week.totals.minutes, week.before.minutes, words.duration],
    [t.stat.volume, week.totals.volume, week.before.volume, (value) => [words.volume(value)]],
    [t.stat.sets, week.totals.sets, week.before.sets, (value) => [[words.rounded(value), '']]],
  ]
  return (
    <Pane className="area-week" label={t.overview.week}>
      <div className="week">
        {week.goal !== undefined && <GoalRing done={done} goal={week.goal} label={t.overview.goal(done, week.goal)} />}
        <div className="week-text">
          <ol className="week-days">
            {Array.from({ length: 7 }, (_, nth) => {
              const day = plusDays(week.from, nth)
              const workout = week.workouts.find((one) => one.start.startsWith(day))
              const state = workout ? 'is-done' : day === today ? 'is-today' : day < today ? 'is-past' : ''
              const mark = (
                <span className="bead">{workout ? <Icon name="check" size={22} /> : Number(day.slice(8))}</span>
              )
              return (
                <li key={day} className={state} aria-current={day === today ? 'date' : undefined}>
                  <span>{words.date(day, { weekday: 'short' }).slice(0, 2)}</span>
                  {workout ? (
                    <a href={link('history', workout.id)} aria-label={workout.name ?? t.workout}>
                      {mark}
                    </a>
                  ) : (
                    mark
                  )}
                  <small>{workout ? (workout.name ?? t.workout) : day === today ? t.today : ''}</small>
                </li>
              )
            })}
          </ol>
          <p className="chips">
            {week.streak > 0 && <Chip tone="accent">{t.overview.streak(week.streak)}</Chip>}
            {week.restWeeks > 0 && <Chip>{t.overview.rest(week.restWeeks)}</Chip>}
          </p>
        </div>
      </div>
      <dl className="compared">
        {compared.map(([label, now, before, figure]) => (
          <div className="stat" key={label}>
            <dt>{label}</dt>
            <dd>
              <Figure of={figure(now)} />
              <span className="track">
                <i style={{ width: `${Math.min(1, before > 0 ? now / before : 1) * 100}%` }} />
              </span>
              <span className="stat-below">{t.overview.lastWeek(words.plain(...figure(before)))}</span>
            </dd>
          </div>
        ))}
      </dl>
    </Pane>
  )
}

const RADIUS = 52

function GoalRing({ done, goal, label }: { done: number; goal: number; label: string }) {
  // Each day of the goal is a stretch of its own.
  const gap = goal > 1 ? 5.5 : 0
  const stretch = 100 / goal
  return (
    <div className="ring" role="img" aria-label={label}>
      <svg viewBox="0 0 120 120" aria-hidden="true">
        {Array.from({ length: goal }, (_, nth) => (
          <circle
            key={nth}
            className={nth < done ? 'is-done' : ''}
            cx="60"
            cy="60"
            r={RADIUS}
            pathLength={100}
            strokeDasharray={`${stretch - gap} ${100 - stretch + gap}`}
            strokeDashoffset={-(nth * stretch + gap / 2)}
          />
        ))}
      </svg>
      <p aria-hidden="true">
        <b>{done}</b>
        <span>/ {goal}</span>
      </p>
    </div>
  )
}

function Next({ next }: { next: NextUp }) {
  const { t, recentDayInside } = useWords()
  const loaded = next.exercises.find((exercise) => exercise.plates)
  return (
    <Pane
      className="area-next pane-accent"
      title={
        <>
          <small>{t.overview.next}</small>
          <a href={link('routines', next.routineId)}>{next.routine}</a>
        </>
      }
      aside={next.lastDone && <span className="quiet">{t.overview.lastDone(recentDayInside(next.lastDone))}</span>}
    >
      {loaded && <Barbell plates={loaded.plates!} unit={loaded.plateUnit!} />}
      <ul className="plan">
        {next.exercises.map((exercise, nth) => (
          <li key={nth}>
            <a href={link('exercises', exercise.id)}>{exercise.name}</a>
            <PlannedSets exercise={exercise} />
          </li>
        ))}
      </ul>
    </Pane>
  )
}

export function PlannedSets({ exercise }: { exercise: Planned }) {
  const { t, weight, weightMoved, plain, clock, distance, sets } = useWords()
  const { minReps, maxReps, seconds, meters, tracking } = exercise
  const each = [
    minReps !== undefined && maxReps !== undefined && (minReps === maxReps ? minReps : `${minReps}–${maxReps}`),
    meters !== undefined && plain(distance(meters, tracking)),
    seconds !== undefined && clock(seconds),
  ].filter(Boolean)
  return (
    <span className="planned">
      {exercise.step !== undefined && (
        <span title={t.overview.earned(plain(weight(Math.abs(exercise.step))))}>
          <Chip tone="good" icon="trending_up">
            {weightMoved(exercise.step)}
          </Chip>
        </span>
      )}
      <span className="quiet">{each.length > 0 ? `${exercise.sets} × ${each.join(' · ')}` : sets(exercise.sets)}</span>
      {exercise.weight !== undefined && <Figure of={weight(exercise.weight)} />}
    </span>
  )
}

function Records({ overview }: { overview: Answer }) {
  const { t, metric, moved, record: named, recentDay } = useWords()
  return (
    <Pane className="area-records" title={t.overview.records}>
      <ul className="rows">
        {overview.records.map((record) => (
          <li key={record.exerciseId}>
            <a className="row" href={link('exercises', record.exerciseId)}>
              <LetterTile name={record.exercise} isRecord />
              <span className="row-text">
                <b>{record.exercise}</b>
                <small>
                  {named(record)} · {recentDay(record.day, 'short')}
                </small>
              </span>
              <span className="row-end">
                <Figure of={metric(record.kind, record.value, record.tracking)} />
                {record.before !== undefined && (
                  <small>{moved(record.kind, record.value - record.before, record.tracking)}</small>
                )}
              </span>
            </a>
          </li>
        ))}
      </ul>
    </Pane>
  )
}

function Bodyweight({ days }: { days: DayValue[] }) {
  const { t, weight, weightMoved } = useWords()
  const averaged = averageOf(days, 14)
  return (
    <Pane className="area-weight" title={t.overview.bodyweight} aside={<All href={link('body')} isShort />}>
      <p className="hero-figure">
        <Figure of={weight(days.at(-1)!.value)} />
        {days.length > 1 && (
          <small>
            {weightMoved(averaged.at(-1)!.value - averaged[0]!.value)} {t.overview.inThreeMonths}
          </small>
        )}
      </p>
      <Sparkline points={averaged} width={260} height={140} />
    </Pane>
  )
}

/** Each day averaged with those up to [length] days back, which evens out what a glass of water does. */
export const averageOf = (days: DayValue[], length = 7): DayValue[] =>
  days.map(({ day }, nth) => {
    const last = days.slice(0, nth + 1).filter((one) => daysBetween(one.day, day) < length)
    return { day, value: last.reduce((sum, one) => sum + one.value, 0) / last.length }
  })

export function WorkoutRow({ workout, isSelected = false }: { workout: WorkoutBrief; isSelected?: boolean }) {
  const { t, date, volume, duration, plain, sets } = useWords()
  const day = workout.start.slice(0, 10)
  return (
    <a
      className={`row row-workout ${isSelected ? 'is-selected' : ''}`}
      href={link('history', workout.id)}
      aria-current={isSelected || undefined}
    >
      <span className="tile tile-day" aria-hidden="true">
        <small>{date(day, { weekday: 'short' }).slice(0, 2)}</small>
        {Number(day.slice(8))}
      </span>
      <span className="row-text">
        <b>{workout.name ?? t.workout}</b>
        <small>
          {plain(...duration(workout.minutes))} · {sets(workout.sets)}
          {workout.volume > 0 && ` · ${plain(volume(workout.volume))}`}
        </small>
      </span>
      {workout.records > 0 && (
        <Chip tone="record" icon="trophy">
          <span aria-label={t.records(workout.records)}>{workout.records}</span>
        </Chip>
      )}
    </a>
  )
}

function Stalled({ overview }: { overview: Answer }) {
  const { t } = useWords()
  return (
    <Pane className="area-stalled" title={t.overview.stalled} aside={<All href={link('progress')} />}>
      <ul className="rows">
        {overview.stalled.map((stall) => (
          <li key={stall.exerciseId}>
            <a className="row" href={link('exercises', stall.exerciseId)}>
              <ExerciseTile name={stall.exercise} picture={stall.picture} />
              <span className="row-text">
                <b>{stall.exercise}</b>
                <small>{t.overview.stalledFor(stall.weeks)}</small>
              </span>
              <Sparkline points={stall.points} />
            </a>
          </li>
        ))}
      </ul>
    </Pane>
  )
}
