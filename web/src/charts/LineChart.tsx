import { type KeyboardEvent, type PointerEvent, useId, useState } from 'react'
import { monthOf, plusMonths, toDate, toDay } from '../data/days'
import type { DayValue } from '../data/types'
import { useWords } from '../texts'
import { at, curve, ticks } from './scales'
import { Tooltip } from './Tooltip'
import { useSize } from './useSize'

const TOP = 14
const BOTTOM = 28
const RIGHT = 12

/**
 * Values over time. The [points] are the line; with [behind], those are faint dots under it (each day's weighing
 * beneath its average).
 */
export function LineChart(props: {
  label: string
  points: DayValue[]
  behind?: DayValue[]
  height?: number
  value: (value: number) => string
  axis: (value: number) => string
  /** What the tooltip adds about a point. */
  about?: (point: DayValue) => string | undefined
  best?: number
  /** The values are seconds. */
  isClock?: boolean
}) {
  const { points, behind = [], height = 260 } = props
  const words = useWords()
  const [ref, { width }] = useSize<HTMLDivElement>()
  const [pointed, setPointed] = useState<number>()
  const wash = useId()

  const values = [...points, ...behind].map((point) => point.value)
  const steps = ticks(Math.min(...values), Math.max(...values), props.isClock)
  const [low, high] = [steps[0]!, steps.at(-1)!]
  const left = Math.max(...steps.map((step) => props.axis(step).length)) * 7.4 + 14
  const [first, last] = [at(points[0]!), at(points.at(-1)!)]
  const x = (time: number) => left + ((time - first) / (last - first || 1)) * Math.max(0, width - left - RIGHT)
  const y = (value: number) => TOP + (1 - (value - low) / (high - low || 1)) * (height - TOP - BOTTOM)
  const places = points.map((point): [number, number] => [
    points.length === 1 ? (left + width) / 2 : x(at(point)),
    y(point.value),
  ])
  const line = curve(places)

  // The first of a month, as many of them as fit.
  const months: number[] = []
  for (
    let month = plusMonths(monthOf(points[0]!.day), 1);
    toDate(`${month}-01`).getTime() <= last;
    month = plusMonths(month, 1)
  ) {
    months.push(toDate(`${month}-01`).getTime())
  }
  // Over more than a year, a month alone could be any of several.
  const isLong = months.length > 13
  const every = Math.max(1, Math.ceil((months.length * (isLong ? 84 : 56)) / Math.max(1, width - left)))

  const nearest = (pointerX: number) =>
    places.reduce(
      (best, [px], nth) => (Math.abs(px - pointerX) < Math.abs(places[best]![0] - pointerX) ? nth : best),
      0,
    )
  const point = (event: PointerEvent<HTMLDivElement>) =>
    setPointed(nearest(event.clientX - event.currentTarget.getBoundingClientRect().left))
  const step = (event: KeyboardEvent) => {
    const move = { ArrowLeft: -1, ArrowRight: 1 }[event.key]
    if (!move) return
    event.preventDefault()
    setPointed((now = points.length - 1) => Math.min(points.length - 1, Math.max(0, now + move)))
  }

  const shown = pointed === undefined ? undefined : points[pointed]
  const end = places.at(-1)!
  return (
    <div
      ref={ref}
      className="line-chart"
      style={{ height }}
      role="img"
      tabIndex={0}
      aria-label={`${props.label}: ${words.shortDay(points[0]!.day)} ${props.value(points[0]!.value)}, ${words.shortDay(
        points.at(-1)!.day,
      )} ${props.value(points.at(-1)!.value)}`}
      onPointerMove={point}
      onPointerDown={point}
      onPointerLeave={() => setPointed(undefined)}
      onKeyDown={step}
      onBlur={() => setPointed(undefined)}
    >
      {width > 0 && (
        <svg width={width} height={height} aria-hidden="true">
          <linearGradient id={wash} x1="0" x2="0" y1="0" y2="1">
            <stop offset="0" stopColor="var(--accent)" stopOpacity="0.22" />
            <stop offset="1" stopColor="var(--accent)" stopOpacity="0" />
          </linearGradient>
          {steps.map((value) => (
            <g key={value}>
              <line className="grid" x1={left} x2={width - RIGHT} y1={y(value)} y2={y(value)} />
              <text className="axis" x={left - 10} y={y(value)} dy="0.35em" textAnchor="end">
                {props.axis(value)}
              </text>
            </g>
          ))}
          {months
            .filter((_, nth) => (months.length - 1 - nth) % every === 0)
            .map((time) => (
              <text key={time} className="axis" x={x(time)} y={height - 6} textAnchor="middle">
                {words.date(toDay(new Date(time)), { month: 'short', ...(isLong && { year: 'numeric' }) })}
              </text>
            ))}
          {behind.map((dot) => (
            <circle key={dot.day} className="dot-behind" cx={x(at(dot))} cy={y(dot.value)} r="2" />
          ))}
          <path
            d={`${line}L${end[0]} ${height - BOTTOM}L${places[0]![0]} ${height - BOTTOM}Z`}
            fill={`url(#${wash})`}
          />
          <path className="line" d={line} pathLength={1} />
          {props.best !== undefined && (
            <circle
              className="dot dot-record"
              cx={places[points.findIndex((entry) => entry.value === props.best)]?.[0]}
              cy={y(props.best)}
              r="5"
            />
          )}
          {shown === undefined ? (
            <circle className="dot" cx={end[0]} cy={end[1]} r="5" />
          ) : (
            <>
              <line
                className="crosshair"
                x1={places[pointed!]![0]}
                x2={places[pointed!]![0]}
                y1={TOP}
                y2={height - BOTTOM}
              />
              <circle className="dot" cx={places[pointed!]![0]} cy={places[pointed!]![1]} r="5" />
            </>
          )}
        </svg>
      )}
      {shown && (
        <Tooltip x={places[pointed!]![0]} y={places[pointed!]![1]} width={width}>
          <b>{props.value(shown.value)}</b>
          <span>{words.shortDay(shown.day)}</span>
          {props.about?.(shown) && <span>{props.about(shown)}</span>}
        </Tooltip>
      )}
    </div>
  )
}

/** The same without anything to read off it: a row's little curve. */
export function Sparkline({
  points,
  height = 36,
  width = 120,
}: {
  points: DayValue[]
  height?: number
  width?: number
}) {
  if (points.length < 2) return null
  const values = points.map((point) => point.value)
  const [low, high] = [Math.min(...values), Math.max(...values)]
  const [first, last] = [at(points[0]!), at(points.at(-1)!)]
  const places = points.map((point): [number, number] => [
    4 + ((at(point) - first) / (last - first)) * (width - 10),
    high === low ? height / 2 : 5 + (1 - (point.value - low) / (high - low)) * (height - 10),
  ])
  const [x, y] = places.at(-1)!
  return (
    <svg className="sparkline" viewBox={`0 0 ${width} ${height}`} width={width} height={height} aria-hidden="true">
      <path className="line" d={curve(places)} pathLength={1} />
      <circle className="end" cx={x} cy={y} r="3" />
    </svg>
  )
}
