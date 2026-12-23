import { useState } from 'react'
import { LineChart } from '../charts/LineChart'
import { plusDays } from '../data/days'
import type { Api, ExerciseInList, ExercisePage, Metric, Muscle } from '../data/types'
import { goTo, link, moveOn, type Route } from '../router'
import { useWords } from '../texts'
import { Dialog } from '../ui/Dialog'
import { ExerciseForm } from '../ui/ExerciseForm'
import { ExercisePicker } from '../ui/ExercisePicker'
import { Switch } from '../ui/fields'
import { MuscleSelect, Search, useFound } from '../ui/Find'
import { useHands } from '../ui/Hands'
import { Icon } from '../ui/Icon'
import { Menu } from '../ui/Menu'
import { Chip, Empty, ExerciseTile, Figure, LetterTile, Pane, Segments, useAnswer } from '../ui/parts'

export function Exercises({ api, route: { id } }: { api: Api; route: Route }) {
  const { t } = useWords()
  const [isMaking, setMaking] = useState(false)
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
        <header className="page-head with-actions">
          <h1>{t.exercises.title}</h1>
          <button
            type="button"
            className="round is-main"
            title={t.exercises.new}
            aria-label={t.exercises.new}
            onClick={() => setMaking(true)}
          >
            <Icon name="add" />
          </button>
        </header>
        <Library api={api} exercises={exercises} openId={openId} />
      </div>
      <div className="detail-pane">
        {exercise ? (
          <Detail key={exercise.id} api={api} exercise={exercise} />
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
      {isMaking && (
        <ExerciseForm
          api={api}
          onClose={() => setMaking(false)}
          onSaved={(exercise) => goTo(link('exercises', exercise.id))}
        />
      )}
    </div>
  )
}

function Library({ api, exercises, openId }: { api: Api; exercises: ExerciseInList[]; openId?: string }) {
  const { t, language, recentDayInside } = useWords()
  const [text, setText] = useState('')
  const [which, setWhich] = useState<'trained' | 'own' | 'all'>(() =>
    exercises.some((one) => one.sessions > 0) ? 'trained' : 'all',
  )
  const [muscle, setMuscle] = useState<Muscle | ''>('')
  const [showsHidden, setShowsHidden] = useState(false)
  const isSearching = text.trim() !== ''
  const found = useFound(api, exercises, text)
    // Looking for a name looks through all of them.
    .filter((one) => isSearching || which === 'all' || (which === 'own' ? one.own : one.sessions > 0))
    .filter((one) => !muscle || one.primary.includes(muscle))
  if (!isSearching) found.sort((a, b) => a.name.localeCompare(b.name, language))
  const shown = found.filter((one) => showsHidden || !one.hidden || one.id === openId)
  const hidden = found.length - shown.length
  const hasOwn = exercises.some((one) => one.own)
  return (
    <>
      <div className="filters">
        <Search value={text} onChange={setText} />
        <Segments
          label={t.exercises.title}
          value={which}
          onChange={setWhich}
          options={[
            { value: 'trained', label: t.exercises.trained },
            ...(hasOwn ? [{ value: 'own' as const, label: t.exercises.own }] : []),
            { value: 'all', label: t.exercises.all },
          ]}
        />
        <MuscleSelect value={muscle} onChange={setMuscle} />
      </div>
      <Pane className="library">
        {shown.length === 0 ? (
          <Empty icon="search" title={t.exercises.none} body={t.exercises.noneBody} />
        ) : (
          <ul className="rows">
            {shown.map((one) => (
              <li key={one.id}>
                <a
                  className={`row ${one.id === openId ? 'is-selected' : ''}`}
                  href={link('exercises', one.id)}
                  aria-current={one.id === openId || undefined}
                >
                  <ExerciseTile name={one.name} picture={one.picture} />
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
                  {one.hidden && <Icon name="visibility_off" size={18} />}
                </a>
              </li>
            ))}
          </ul>
        )}
        {(hidden > 0 || showsHidden) && (
          <button type="button" className="tonal" onClick={() => setShowsHidden(!showsHidden)}>
            {showsHidden ? t.exercises.hideHidden : t.exercises.showHidden(hidden)}
          </button>
        )}
      </Pane>
    </>
  )
}

const RANGES = { quarter: 91, half: 182, all: Infinity }

function Detail({ api, exercise }: { api: Api; exercise: ExercisePage }) {
  const words = useWords()
  const { t } = words
  const hands = useHands()
  const [isEditing, setEditing] = useState(false)
  const [isReplacing, setReplacing] = useState(false)
  const { id, name, hidden } = exercise
  const isUsed = exercise.sessions.length > 0 || exercise.routines.length > 0
  const hide = () =>
    hands.change(
      'edit_exercise',
      { exercise: id, archived: !hidden },
      hidden ? t.exercises.shownAgain(name) : t.exercises.isHidden(name),
    )
  const remove = async () => {
    if (await hands.change('delete_exercise', { exercise: id }, t.deleted(name))) moveOn(link('exercises'))
  }
  return (
    <article className="detail">
      <div className="exercise-head">
        <header className="page-head with-actions">
          <a className="round only-narrow" href={link('exercises')} aria-label={t.back}>
            <Icon name="arrow_back" />
          </a>
          <h1>{exercise.name}</h1>
          <button type="button" className="tonal" onClick={() => setEditing(true)}>
            <Icon name="edit" size={18} />
            {t.edit.edit}
          </button>
          <Menu
            label={t.more}
            items={[
              isUsed && { icon: 'swap_horiz', label: t.exercises.replace, onPick: () => setReplacing(true) },
              {
                icon: 'visibility_off',
                label: hidden ? t.exercises.showAgain : t.exercises.hide,
                onPick: () => void hide(),
              },
              exercise.own &&
                !isUsed && {
                  icon: 'delete',
                  label: t.exercises.delete,
                  isDangerous: true,
                  onPick: () => void remove(),
                },
            ]}
          />
          <p className="chips">
            {hidden && <Chip icon="visibility_off">{t.exercises.hidden}</Chip>}
            {exercise.own && <Chip>{t.exercises.isOwn}</Chip>}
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
            <OwnChips exercise={exercise} />
          </p>
        </header>
        <Pictures pictures={exercise.pictures} />
      </div>
      {exercise.metrics.length > 0 && exercise.sessions.length > 0 && <Curves exercise={exercise} />}
      {exercise.note && (
        <Pane className="pane-note" title={t.exercises.note}>
          <p>{exercise.note}</p>
        </Pane>
      )}
      {exercise.sessions.length === 0 ? (
        <>
          <HowTo steps={exercise.howTo} />
          <Pane>
            <Empty icon="monitoring" title={t.exercises.noSessions} body={t.exercises.noSessionsBody} />
          </Pane>
        </>
      ) : (
        <>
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
          <HowTo steps={exercise.howTo} />
          <Sessions exercise={exercise} />
        </>
      )}
      {isEditing && <ExerciseForm api={api} exercise={exercise} onClose={() => setEditing(false)} />}
      {isReplacing && <Replace api={api} exercise={exercise} onClose={() => setReplacing(false)} />}
    </article>
  )
}

/** How it starts and how it ends, one after the other, so the movement shows. Nothing when they can't be had. */
function Pictures({ pictures }: { pictures: string[] }) {
  const [missing, setMissing] = useState<string[]>([])
  const shown = pictures.filter((picture) => !missing.includes(picture))
  if (shown.length === 0) return null
  return (
    <div className="exercise-pictures" aria-hidden="true">
      {shown.map((picture) => (
        <img key={picture} src={picture} alt="" onError={() => setMissing((others) => [...others, picture])} />
      ))}
    </div>
  )
}

/** How it's done, step by step: the catalog has this in English only, as on the phone. */
function HowTo({ steps }: { steps: string[] }) {
  const { t } = useWords()
  if (steps.length === 0) return null
  return (
    <Pane title={t.exercises.howTo}>
      <ol className="how-to" lang="en">
        {steps.map((step, nth) => (
          <li key={nth}>{step}</li>
        ))}
      </ol>
    </Pane>
  )
}

/** The routines it's in, and what it has of its own: rests and a step, as far as it does. */
function OwnChips({ exercise }: { exercise: ExercisePage }) {
  const { t, clock, plain, weight } = useWords()
  const { rest, warmupRest, loadStep } = exercise
  const restOf = (seconds: number) => (seconds > 0 ? clock(seconds) : t.edit.noRest)
  return (
    <>
      {exercise.routines.map((routine) => (
        <a key={routine.id} className="chip chip-accent" href={link('routines', routine.id)}>
          <Icon name="fitness_center" size={16} />
          {routine.name}
        </a>
      ))}
      {rest !== undefined && <Chip icon="timer">{restOf(rest)}</Chip>}
      {warmupRest !== undefined && (
        <Chip icon="timer">
          {t.history.warmup}: {restOf(warmupRest)}
        </Chip>
      )}
      {loadStep !== undefined && (
        <Chip>
          {t.exercises.loadStep}: {plain(weight(loadStep))}
        </Chip>
      )}
    </>
  )
}

/** Puts another exercise in this one's place, in routines or in the history too. */
function Replace({ api, exercise, onClose }: { api: Api; exercise: ExercisePage; onClose: () => void }) {
  const { t } = useWords()
  const hands = useHands()
  const [other, setOther] = useState<ExerciseInList>()
  const [inWorkouts, setInWorkouts] = useState(false)
  const [isGone, setGone] = useState(false)
  if (!other) {
    return (
      <ExercisePicker
        api={api}
        title={t.edit.swapFor(exercise.name)}
        isSingle
        insteadOf={{ id: exercise.id, tracking: exercise.tracking, isStrict: true }}
        onPicked={([one]) => setOther(one)}
        onClose={onClose}
      />
    )
  }
  const replace = async () => {
    const done = await hands.change(
      'replace_exercise',
      {
        exercise: exercise.id,
        with: other.id,
        inWorkouts,
        // Out of the way it's hidden, and one of the user's own that nothing uses any more is deleted.
        afterwards: !isGone ? 'keep' : exercise.own && inWorkouts ? 'delete' : 'archive',
      },
      t.exercises.replaced(exercise.name, other.name),
    )
    if (!done) return
    onClose()
    goTo(link('exercises', other.id))
  }
  return (
    <Dialog
      title={t.exercises.replaceTitle}
      onClose={onClose}
      onDone={() => void replace()}
      actions={
        <>
          <button type="button" className="plain" onClick={onClose}>
            {t.cancel}
          </button>
          <button type="submit" className="main-action">
            {t.exercises.doReplace}
          </button>
        </>
      }
    >
      <div className="swap">
        <span>{exercise.name}</span>
        <Icon name="arrow_forward" />
        <b>{other.name}</b>
      </div>
      <p>{t.exercises.replaceBody(exercise.routines.length)}</p>
      <Switch
        label={t.exercises.inWorkouts}
        hint={t.exercises.inWorkoutsHint(exercise.sessions.length)}
        isOn={inWorkouts}
        onChange={setInWorkouts}
      />
      <Switch
        label={exercise.own && inWorkouts ? t.exercises.thenDelete : t.exercises.thenHide}
        isOn={isGone}
        onChange={setGone}
      />
    </Dialog>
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
