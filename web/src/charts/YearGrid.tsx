import { useLayoutEffect, useState } from 'react'
import { plusDays } from '../data/days'
import type { Progress } from '../data/types'
import { link } from '../router'
import { useWords } from '../texts'
import { Tooltip } from './Tooltip'
import { useSize } from './useSize'

const SMALLEST = 17
const LARGEST = 24
const GAP = 4
const LEFT = 30
const TOP = 22
/** The pane's, which the grid reaches across to scroll under its rim. */
const PADDING = 44

/** Every day of the last year, darker with more sets, and under each week whether it reached the goal. */
export function YearGrid({ progress }: { progress: Progress }) {
  const { t, date, shortDay, sets, today } = useWords()
  const [scroller, room] = useSize<HTMLDivElement>()
  const [pointed, setPointed] = useState<{ x: number; y: number; title: string; detail: string }>()
  const { weeks } = progress
  // The year fills the pane; where that would make the days tiny, it scrolls.
  const SLOT = Math.min(LARGEST, Math.max(SMALLEST, (room.width - PADDING - LEFT + GAP) / weeks.length))
  const CELL = SLOT - GAP
  const width = LEFT + weeks.length * SLOT - GAP
  const height = TOP + 7 * SLOT + 18
  const byDay = new Map(progress.days.map((day) => [day.day, day]))
  const most = Math.max(1, ...progress.days.map((day) => day.sets))
  // The latest weeks matter most: on a phone, that's where it starts.
  useLayoutEffect(() => {
    scroller.current?.scrollTo({ left: width })
  }, [scroller, width])

  return (
    <div className="year-grid" ref={scroller}>
      <div style={{ width, height, position: 'relative' }} onPointerLeave={() => setPointed(undefined)}>
        <svg width={width} height={height}>
          {weeks.map((week, nth) => {
            const month = date(week.from, { month: 'short' })
            const isNew = nth > 0 && week.from.slice(0, 7) !== weeks[nth - 1]!.from.slice(0, 7)
            return (
              isNew &&
              nth < weeks.length - 1 && (
                <text key={week.from} className="axis" x={LEFT + nth * SLOT} y={12}>
                  {month}
                </text>
              )
            )
          })}
          {[0, 2, 4].map((weekday) => (
            <text key={weekday} className="axis" x={0} y={TOP + weekday * SLOT + CELL / 2} dy="0.35em">
              {date(plusDays(weeks[0]!.from, weekday), { weekday: 'short' }).slice(0, 2)}
            </text>
          ))}
          {weeks.map((week, nth) => (
            <g key={week.from} transform={`translate(${LEFT + nth * SLOT} ${TOP})`}>
              {Array.from({ length: 7 }, (_, weekday) => {
                const day = plusDays(week.from, weekday)
                if (day > today) return null
                const done = byDay.get(day)
                const names = done?.workouts.map((workout) => workout.name ?? t.workout).join(', ')
                const share = done
                  ? done.sets > most * 0.85
                    ? 'full'
                    : done.sets > most * 0.7
                      ? 'moderate'
                      : 'light'
                  : 'none'
                const cell = (
                  <rect
                    y={weekday * SLOT}
                    width={CELL}
                    height={CELL}
                    rx={5}
                    className={`day load-${share} ${day === today ? 'is-today' : ''}`}
                    onPointerEnter={() =>
                      setPointed({
                        x: LEFT + nth * SLOT + CELL / 2,
                        y: TOP + weekday * SLOT,
                        title: names ?? t.progress.noTraining,
                        detail: done ? `${shortDay(day)}, ${sets(done.sets)}` : shortDay(day),
                      })
                    }
                  />
                )
                return done ? (
                  <a key={day} href={link('history', done.workouts[0]!.id)} aria-label={`${names}, ${shortDay(day)}`}>
                    {cell}
                  </a>
                ) : (
                  <g key={day}>{cell}</g>
                )
              })}
              <circle className={`week-result is-${week.result ?? 'open'}`} cx={CELL / 2} cy={7 * SLOT + 6} r="3" />
            </g>
          ))}
        </svg>
        {pointed && (
          <Tooltip x={pointed.x} y={pointed.y} width={width}>
            <b>{pointed.title}</b>
            <span>{pointed.detail}</span>
          </Tooltip>
        )}
      </div>
    </div>
  )
}
