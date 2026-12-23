import { type PointerEvent, useState } from 'react'
import { ticks } from './scales'
import { Tooltip } from './Tooltip'
import { useSize } from './useSize'

const TOP = 14
const BOTTOM = 28

export interface Bar {
  key: string
  value: number
  /** Under the bar, when there's room. */
  name?: string
  title: string
  detail?: string
  isStrong?: boolean
}

export function BarChart(props: {
  label: string
  bars: Bar[]
  /** Without one, it's as high as there's room. */
  height?: number
  value: (value: number) => string
  axis: (value: number) => string
  /** The scale starts here instead of at the lowest round value under the bars. */
  hasValues?: boolean
}) {
  const { bars } = props
  const [ref, size] = useSize<HTMLDivElement>()
  const width = size.width
  const height = props.height ?? size.height
  const [pointed, setPointed] = useState<number>()
  const steps = ticks(0, Math.max(...bars.map((bar) => bar.value), 1))
  const top = steps.at(-1)!
  const left = Math.max(...steps.map((step) => props.axis(step).length)) * 7.4 + 14
  const slot = Math.max(0, width - left) / bars.length
  const thick = Math.min(24, Math.max(2, slot - 2))
  const y = (value: number) => TOP + (1 - value / top) * (height - TOP - BOTTOM)
  const x = (nth: number) => left + slot * (nth + 0.5)
  const point = (event: PointerEvent<HTMLDivElement>) => {
    const nth = Math.floor((event.clientX - event.currentTarget.getBoundingClientRect().left - left) / slot)
    setPointed(nth >= 0 && nth < bars.length ? nth : undefined)
  }
  const shown = pointed === undefined ? undefined : bars[pointed]

  return (
    <div
      ref={ref}
      className={`bar-chart ${props.height ? '' : 'is-filling'}`}
      style={{ height: props.height }}
      role="img"
      aria-label={`${props.label}: ${bars.at(-1)?.title}, ${props.value(bars.at(-1)?.value ?? 0)}`}
      onPointerMove={point}
      onPointerDown={point}
      onPointerLeave={() => setPointed(undefined)}
    >
      {width > 0 && (
        <svg width={width} height={height} aria-hidden="true">
          {!props.hasValues &&
            steps.map((value) => (
              <g key={value}>
                <line className="grid" x1={left} x2={width} y1={y(value)} y2={y(value)} />
                <text className="axis" x={left - 10} y={y(value)} dy="0.35em" textAnchor="end">
                  {props.axis(value)}
                </text>
              </g>
            ))}
          {bars.map((bar, nth) => {
            const tall = Math.max(bar.value > 0 ? 3 : 0, y(0) - y(bar.value))
            const round = Math.min(4, thick / 2, tall)
            return (
              <g key={bar.key}>
                {tall > 0 && (
                  <path
                    className={`bar ${bar.isStrong ? 'is-strong' : ''} ${pointed === nth ? 'is-pointed' : ''}`}
                    d={`M${x(nth) - thick / 2} ${y(0)}v${-(tall - round)}q0 ${-round} ${round} ${-round}h${thick - 2 * round}q${round} 0 ${round} ${round}v${tall - round}Z`}
                  />
                )}
                {bar.name && (
                  <text className="axis" x={x(nth)} y={height - 6} textAnchor="middle">
                    {bar.name}
                  </text>
                )}
              </g>
            )
          })}
        </svg>
      )}
      {shown && (
        <Tooltip x={x(pointed!)} y={y(shown.value)} width={width}>
          <b>{props.value(shown.value)}</b>
          <span>{shown.title}</span>
          {shown.detail && <span>{shown.detail}</span>}
        </Tooltip>
      )}
    </div>
  )
}
