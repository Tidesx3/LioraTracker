import { toDate } from '../data/days'
import type { DayValue } from '../data/types'

const HOUR = 3_600
/** What's round in seconds. */
const CLOCK = [1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1_800, HOUR]

/** Round values that cover [low] to [high] in about [count] steps. */
export function ticks(low: number, high: number, isClock = false, count = 4): number[] {
  const span = high - low || Math.abs(high) || 1
  const rough = span / count
  const power = 10 ** Math.floor(Math.log10(rough))
  const round = isClock ? CLOCK : [1, 2, 2.5, 5, 10].map((factor) => factor * power)
  const step = round.find((value) => value >= rough) ?? Math.ceil(rough / HOUR) * HOUR
  const from = Math.floor(low / step) * step
  const steps = Math.max(1, Math.ceil((high - from) / step - 1e-9))
  return Array.from({ length: steps + 1 }, (_, nth) => Number((from + nth * step).toFixed(6)))
}

export const at = (point: DayValue) => toDate(point.day).getTime()

/** A smooth way through the points that never rises above or falls below its neighbours. */
export function curve(points: [x: number, y: number][]): string {
  if (points.length === 0) return ''
  const slopes = points.slice(1).map(([x, y], nth) => (y - points[nth]![1]) / (x - points[nth]![0] || 1))
  const tangents = points.map((_, nth) => {
    const [before, after] = [slopes[nth - 1], slopes[nth]]
    if (before === undefined || after === undefined) return before ?? after ?? 0
    return before * after <= 0 ? 0 : (2 * before * after) / (before + after)
  })
  const text = (value: number) => value.toFixed(1)
  return points.reduce((path, [x, y], nth) => {
    if (nth === 0) return `M${text(x)} ${text(y)}`
    const [fromX, fromY] = points[nth - 1]!
    const third = (x - fromX) / 3
    return `${path}C${text(fromX + third)} ${text(fromY + tangents[nth - 1]! * third)} ${text(x - third)} ${text(
      y - tangents[nth]! * third,
    )} ${text(x)} ${text(y)}`
  }, '')
}
