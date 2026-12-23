import { useState } from 'react'
import { BarChart } from '../charts/BarChart'
import { Sparkline } from '../charts/LineChart'
import { YearGrid } from '../charts/YearGrid'
import type { Api, Muscle, Progress as Answer } from '../data/types'
import { link } from '../router'
import { useWords } from '../texts'
import { BodyFigure, LoadLegend } from '../ui/BodyFigure'
import { MuscleBars } from '../ui/MuscleBars'
import { Chip, Empty, ExerciseTile, Figure, Pane, RoundButton, Segments, useAnswer } from '../ui/parts'

export function Progress({ api }: { api: Api }) {
  const { t } = useWords()
  const progress = useAnswer(api, (api) => api.progress())?.answer
  if (!progress) return null
  if (progress.bests.length === 0) {
    return (
      <div>
        <header className="page-head">
          <h1>{t.progress.title}</h1>
        </header>
        <Pane className="pane-roomy">
          <Empty icon="monitoring" title={t.progress.none} body={t.progress.noneBody} />
        </Pane>
      </div>
    )
  }
  return (
    <div className="progress">
      <header className="page-head">
        <h1>{t.progress.title}</h1>
      </header>
      <Year progress={progress} />
      <Weekly progress={progress} />
      <Muscles progress={progress} />
      <Bests progress={progress} />
    </div>
  )
}

function Year({ progress }: { progress: Answer }) {
  const { t } = useWords()
  const trained = progress.weeks.filter((week) => week.workouts > 0)
  const workouts = trained.reduce((sum, week) => sum + week.workouts, 0)
  return (
    <Pane
      className="area-year"
      title={t.progress.year}
      aside={<span className="quiet">{t.progress.yearSum(workouts, trained.length)}</span>}
    >
      <YearGrid progress={progress} />
      <footer className="year-foot">
        <p className="chips">
          {progress.streak > 0 && <Chip tone="accent">{t.overview.streak(progress.streak)}</Chip>}
          {progress.restWeeks > 0 && <Chip>{t.overview.rest(progress.restWeeks)}</Chip>}
        </p>
        <ul className="legend">
          <li>{t.progress.fewer}</li>
          <li className="swatches" aria-hidden="true">
            <i className="load-light" />
            <i className="load-moderate" />
            <i className="load-full" />
          </li>
          <li>{t.progress.more}</li>
          <li className="legend-gap">
            <i className="week-result is-met" />
            {t.progress.met}
          </li>
          <li>
            <i className="week-result is-rested" />
            {t.progress.rested}
          </li>
        </ul>
      </footer>
    </Pane>
  )
}

function Weekly({ progress }: { progress: Answer }) {
  const words = useWords()
  const { t } = words
  const [what, setWhat] = useState<'volume' | 'sets' | 'workouts'>('volume')
  const weeks = progress.weeks.slice(-26)
  const months = new Set<string>()
  return (
    <Pane
      className="area-weekly"
      title={t.progress.weekly}
      aside={
        <Segments
          label={t.progress.weekly}
          value={what}
          onChange={setWhat}
          options={(['volume', 'sets', 'workouts'] as const).map((value) => ({
            value,
            label: t.stat[value],
          }))}
        />
      }
    >
      <BarChart
        label={`${t.progress.weekly}, ${t.stat[what]}`}
        value={(value) =>
          what === 'volume' ? words.plain([words.rounded(value), words.units.weight]) : words.rounded(value)
        }
        axis={words.rounded}
        bars={weeks.map((week, nth) => {
          const month = words.date(week.from, { month: 'short' })
          const isNew = nth > 0 && !months.has(month) && week.from.slice(8) <= '07'
          months.add(month)
          return {
            key: week.from,
            value: what === 'volume' ? words.shown('volume', week.volume, 'weight_reps') : week[what],
            name: isNew ? month : undefined,
            title: t.progress.weekOf(words.shortDay(week.from)),
            detail:
              week.workouts === 0
                ? t.progress.noTraining
                : [t.workouts(week.workouts), week.result === 'rested' ? t.progress.rested : '']
                    .filter(Boolean)
                    .join(' · '),
            isStrong: nth === weeks.length - 1,
          }
        })}
      />
    </Pane>
  )
}

function Muscles({ progress }: { progress: Answer }) {
  const { t, shortDay } = useWords()
  const [ago, setAgo] = useState(0)
  const [pointed, setPointed] = useState<Muscle>()
  const week = progress.weeks[progress.weeks.length - 1 - ago]!
  return (
    <Pane
      className="area-muscles"
      title={t.progress.muscles}
      aside={
        <div className="stepper">
          <RoundButton
            icon="chevron_left"
            label={t.progress.previousWeek}
            disabled={ago >= progress.weeks.length - 1}
            onClick={() => setAgo(ago + 1)}
          />
          <span>{ago === 0 ? t.overview.week : t.progress.weekOf(shortDay(week.from))}</span>
          <RoundButton
            icon="chevron_right"
            label={t.progress.nextWeek}
            disabled={ago === 0}
            onClick={() => setAgo(ago - 1)}
          />
        </div>
      }
    >
      <div className="muscles">
        <BodyFigure sets={week.muscles} highlighted={pointed} />
        {week.sets === 0 ? <p>{t.progress.restWeek}</p> : <MuscleBars sets={week.muscles} onPoint={setPointed} />}
      </div>
      <footer className="pane-foot">
        <LoadLegend />
        <small>{t.progress.enough}</small>
      </footer>
    </Pane>
  )
}

const FIRST_BESTS = 12

function Bests({ progress }: { progress: Answer }) {
  const words = useWords()
  const { t } = words
  const [isAll, setAll] = useState(false)
  const shown = isAll ? progress.bests : progress.bests.slice(0, FIRST_BESTS)
  return (
    <Pane className="area-bests" title={t.progress.bests}>
      <table className="bests">
        <thead>
          <tr>
            <th>{t.progress.exercise}</th>
            <th className="is-wide">{t.progress.trend}</th>
            <th className="is-number">{t.progress.change}</th>
            <th className="is-number">{t.progress.best}</th>
          </tr>
        </thead>
        <tbody>
          {shown.map((best) => (
            <tr key={best.exerciseId}>
              <td>
                <a className="row" href={link('exercises', best.exerciseId)}>
                  <ExerciseTile name={best.exercise} picture={best.picture} />
                  <span className="row-text">
                    <b>{best.exercise}</b>
                    {best.stalledWeeks ? (
                      <small className="is-stalled">{t.overview.stalledFor(best.stalledWeeks)}</small>
                    ) : (
                      best.muscle && <small>{t.muscle[best.muscle]}</small>
                    )}
                  </span>
                </a>
              </td>
              <td className="is-wide">
                <Sparkline points={best.points} width={160} />
              </td>
              <td className={`is-number ${best.change ? 'is-up' : 'quiet'}`}>
                {best.change === undefined
                  ? ''
                  : best.change === 0
                    ? t.progress.same
                    : words.moved(best.metric, best.change, best.tracking)}
              </td>
              <td className="is-number">
                <Figure of={words.metric(best.metric, best.value, best.tracking)} />
                <small>
                  {t.metricShort[best.metric]} · {words.shortDay(best.day)}
                </small>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {shown.length < progress.bests.length && (
        <button type="button" className="tonal" onClick={() => setAll(true)}>
          {t.progress.showMore(progress.bests.length - shown.length)}
        </button>
      )}
    </Pane>
  )
}
