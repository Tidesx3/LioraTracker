import { createContext, type ReactNode, useContext } from 'react'
import { daysBetween, toDate } from '../data/days'
import type { Day, DayValue, Metric, Moment, RecordBroken, RecordKind, SetDone, Tracking, Units } from '../data/types'
import { de } from './de'
import { en, type Texts } from './en'

export type Language = 'en' | 'de'
export const LANGUAGES: Record<Language, { name: string; texts: Texts }> = {
  en: { name: 'English', texts: en },
  de: { name: 'Deutsch', texts: de },
}

const NBSP = String.fromCharCode(0xa0)
const MINUS = String.fromCharCode(0x2212)

/** How many kilograms or metres one of each is. */
const SIZE = { kg: 1, lb: 0.45359237, cm: 0.01, in: 0.0254, m: 1, yd: 0.9144, km: 1_000, mi: 1_609.344 }
/** Pounds come in whole and half ones: a weight converted from kilograms would otherwise read like "176.37 lb". */
const DIGITS = { kg: 2, lb: 1 }

const MEASURED_IN: Record<Metric | RecordKind, 'weight' | 'reps' | 'time' | 'distance' | 'pace'> = {
  estimated_1rm: 'weight',
  heaviest_weight: 'weight',
  least_assistance: 'weight',
  volume: 'weight',
  best_set_volume: 'weight',
  rep_max: 'weight',
  most_reps: 'reps',
  total_reps: 'reps',
  longest_duration: 'time',
  total_duration: 'time',
  longest_distance: 'distance',
  best_pace: 'pace',
}

/** How a value is written into a field, and read out of it again. */
export interface Typing<Value> {
  write: (value: Value) => string
  read: (text: string) => { value: Value | undefined } | 'wrong'
}
export interface Range {
  min: number
  max: number
}

const MOST_REPS = 10_000
const MOST_SECONDS = 24 * 3_600
/** As long as anyone rests. */
export const MOST_REST = 3_600

/** A figure and its unit, apart: the unit is set smaller. */
export type Figured = [figure: string, unit: string]

const sent = (stored: number, unit: keyof typeof SIZE) => `${Number((stored / SIZE[unit]).toFixed(3))} ${unit}`

/** Texts in one language, and numbers, units and dates the way that language writes them. */
export class Words {
  readonly t: Texts

  constructor(
    readonly language: Language,
    readonly today: Day,
    readonly units: Units,
    readonly weekStartsOn: number,
  ) {
    this.t = LANGUAGES[language].texts
  }

  number = (value: number, digits = 2) =>
    new Intl.NumberFormat(this.language, { maximumFractionDigits: digits }).format(value)
  rounded = (value: number) => this.number(value, 0)
  sets = (count: number) => this.t.sets(count, this.number(count, 1))
  /** A difference, with its sign. */
  signed = (value: number, text: (value: number) => string = this.number) => {
    const size = text(Math.abs(value))
    return size === text(0) ? size : `${value > 0 ? '+' : MINUS}${size}`
  }
  /** A change by a share of what was there: "+6%", or "+6 %" in German. */
  share = (change: number) =>
    this.signed(change, new Intl.NumberFormat(this.language, { style: 'percent', maximumFractionDigits: 0 }).format)

  weight = (kilograms: number, unit = this.units.weight): Figured => [
    this.number(kilograms / SIZE[unit], DIGITS[unit]),
    unit,
  ]
  volume = (kilograms: number): Figured => [this.rounded(kilograms / SIZE[this.units.weight]), this.units.weight]
  length = (meters: number): Figured => [this.number(meters / SIZE[this.units.length], 1), this.units.length]
  /** Runs and rides in kilometres or miles, carries in metres or yards. */
  distance = (meters: number, tracking: Tracking): Figured => {
    const unit = this.distanceUnit(tracking)
    return [this.number(meters / SIZE[unit]), unit]
  }

  /** Seconds as a clock shows them: 0:45, 1:30, 1:05:00. */
  clock = (seconds: number) => {
    const all = Math.round(seconds)
    const two = (value: number) => String(value).padStart(2, '0')
    const [hours, minutes] = [Math.floor(all / 3600), Math.floor((all % 3600) / 60)]
    return `${hours > 0 ? `${hours}:${two(minutes)}` : minutes}:${two(all % 60)}`
  }
  duration = (minutes: number): Figured[] => {
    const hours = Math.floor(minutes / 60)
    const rest: Figured = [String(minutes % 60), this.t.minutes]
    if (hours === 0) return [rest]
    const whole: Figured = [String(hours), this.t.hours]
    return minutes % 60 === 0 ? [whole] : [whole, rest]
  }

  /** A stored value in the unit it's shown in, so a chart's steps are round numbers in the unit that's read. */
  shown = (metric: Metric | RecordKind, value: number, tracking: Tracking): number => {
    switch (MEASURED_IN[metric]) {
      case 'weight':
        return value / SIZE[this.units.weight]
      case 'distance':
        return value / SIZE[this.distanceUnit(tracking)]
      case 'pace':
        return (value * SIZE[this.units.distance]) / SIZE.km
      default:
        return value
    }
  }
  allShown = (metric: Metric, points: DayValue[], tracking: Tracking): DayValue[] =>
    points.map(({ day, value }) => ({ day, value: this.shown(metric, value, tracking) }))

  /** What a chart's axis says for a value that's [shown]. */
  axis = (metric: Metric | RecordKind) => (shown: number) => {
    switch (MEASURED_IN[metric]) {
      case 'weight':
        // A tonne of volume needs no decimals.
        return this.number(shown, shown >= 1_000 ? 0 : 1)
      case 'time':
      case 'pace':
        return this.clock(shown)
      default:
        return this.number(shown)
    }
  }
  /** The same with its unit. */
  figure = (metric: Metric | RecordKind, shown: number, tracking: Tracking): Figured => {
    const text = this.axis(metric)(shown)
    switch (MEASURED_IN[metric]) {
      case 'weight':
        return [text, this.units.weight]
      case 'reps':
        return [text, this.t.reps(shown)]
      case 'time':
        return [text, '']
      case 'distance':
        return [text, this.distanceUnit(tracking)]
      case 'pace':
        return [text, `/${this.units.distance}`]
    }
  }
  metric = (metric: Metric | RecordKind, value: number, tracking: Tracking): Figured =>
    this.figure(metric, this.shown(metric, value, tracking), tracking)
  /** How far a value moved, signed and in the shown unit. */
  moved = (metric: Metric | RecordKind, by: number, tracking: Tracking) =>
    this.signed(this.shown(metric, by, tracking), this.axis(metric))
  weightMoved = (kilograms: number) =>
    `${this.signed(kilograms / SIZE[this.units.weight], (value) => this.number(value, 1))}${NBSP}${this.units.weight}`
  record = ({ kind, reps }: RecordBroken) => (kind === 'rep_max' ? this.t.repMax(reps ?? 1) : this.t.record[kind])

  plain = (...figures: Figured[]) =>
    figures.map(([figure, unit]) => (unit ? `${figure}${NBSP}${unit}` : figure)).join(NBSP)

  /** How big a file is. */
  size = (bytes: number) => {
    const [value, unit] = bytes < 1e6 ? [bytes / 1e3, 'kilobyte'] : [bytes / 1e6, 'megabyte']
    return new Intl.NumberFormat(this.language, {
      style: 'unit',
      unit,
      maximumFractionDigits: value < 10 ? 1 : 0,
    }).format(value)
  }

  /** What a set says, piece by piece, and what stands between them. */
  setParts = (set: SetDone, tracking: Tracking): { parts: Figured[]; between: '×' | '·' } => {
    const weight = set.weight === undefined ? undefined : this.weight(set.weight)
    if (set.reps !== undefined) {
      return weight
        ? { parts: [weight, [this.rounded(set.reps), '']], between: '×' }
        : { parts: [[this.rounded(set.reps), this.t.reps(set.reps)]], between: '×' }
    }
    const distance = set.meters === undefined ? undefined : this.distance(set.meters, tracking)
    const time: Figured | undefined = set.seconds === undefined ? undefined : [this.clock(set.seconds), '']
    return { parts: [weight, distance, time].filter((part) => part !== undefined), between: '·' }
  }
  /** "85 kg × 6", "12 reps", "5 km · 25:00". */
  set = (set: SetDone, tracking: Tracking): string => {
    const { parts, between } = this.setParts(set, tracking)
    return parts.map((part) => this.plain(part)).join(` ${between} `) || '–'
  }

  /** A number as people type it, with a comma or a point; [size] is how much one of the shown ones is as it's stored. */
  private typed = (digits: number, size: number, most: number, least = 0): Typing<number> => {
    const format = new Intl.NumberFormat(this.language, { maximumFractionDigits: digits, useGrouping: false })
    return {
      write: (value) => format.format(value / size),
      read: (text) => {
        const plain = text.trim().replace(',', '.')
        if (plain === '') return { value: undefined }
        const value = Number(plain) * size
        // Hundredths of a gram are only what counting in binary leaves behind.
        return /^\d*\.?\d*$/.test(plain) && value >= least && value <= most
          ? { value: Math.round(value * 1e6) / 1e6 }
          : 'wrong'
      },
    }
  }
  typeWeight = () => this.typed(DIGITS[this.units.weight], SIZE[this.units.weight], 1_000)
  typeLength = () => this.typed(1, SIZE[this.units.length], 5)
  typeDistance = (tracking: Tracking) => this.typed(2, SIZE[this.distanceUnit(tracking)], 1_000_000)
  typePercent = () => this.typed(1, 1, 99)
  /** How hard it was, in halves from 1 to 10. */
  typeEffort = (): Typing<number> => {
    const { write, read } = this.typed(1, 1, 10, 1)
    return {
      write,
      read: (text) => {
        const it = read(text)
        return it !== 'wrong' && it.value !== undefined && it.value % 0.5 !== 0 ? 'wrong' : it
      },
    }
  }
  /** A weight or a length as an operation takes it, in the unit it was typed in, so nothing is lost on the way. */
  sentWeight = (kilograms: number) => sent(kilograms, this.units.weight)
  sentLength = (meters: number) => sent(meters, this.units.length)

  /** Reps, or a range of them: "8", "8-12", as it comes. */
  typeReps = (canRange: boolean): Typing<Range> => ({
    write: ({ min, max }) => (min === max ? String(min) : `${min}–${max}`),
    read: (text) => {
      if (text.trim() === '') return { value: undefined }
      const [, low, top = low] = /^\s*(\d{1,5})(?:\s*(?:-|–|—|to|bis)\s*(\d{1,5}))?\s*$/i.exec(text) ?? []
      const [min, max] = [Number(low), Number(top)]
      if (low === undefined || max > MOST_REPS || (!canRange && min !== max)) return 'wrong'
      return min <= max ? { value: { min, max } } : 'wrong'
    },
  })
  /** A time in seconds: "1:30", "1,30" as a keypad for numbers has it, or "90". */
  typeTime = (most = MOST_SECONDS): Typing<number> => ({
    write: this.clock,
    read: (text) => {
      if (text.trim() === '') return { value: undefined }
      if (!/^\s*\d{1,5}([:.,][0-5]?\d){0,2}\s*$/.test(text)) return 'wrong'
      const value = text.split(/[:.,]/).reduce((sum, part) => sum * 60 + Number(part), 0)
      return value <= most ? { value } : 'wrong'
    },
  })
  /** How long a workout took, in minutes: "75", or "1:15". */
  typeMinutes = (): Typing<number> => ({
    write: String,
    read: (text) => {
      if (!/^\s*\d{1,4}([:.,][0-5]\d)?\s*$/.test(text)) return 'wrong'
      const value = text.split(/[:.,]/).reduce((sum, part) => sum * 60 + Number(part), 0)
      return value >= 1 && value * 60 <= MOST_SECONDS ? { value } : 'wrong'
    },
  })
  /** What a set's distance is counted in. */
  distanceUnit = (tracking: Tracking) =>
    tracking === 'distance_duration' ? this.units.distance : this.units.distance === 'km' ? 'm' : 'yd'

  date = (day: Day, options: Intl.DateTimeFormatOptions) =>
    new Intl.DateTimeFormat(this.language, { ...options, timeZone: 'UTC' }).format(toDate(day))
  time = (moment: Moment) =>
    new Intl.DateTimeFormat(this.language, { hour: 'numeric', minute: '2-digit', timeZone: 'UTC' }).format(
      new Date(`${moment}:00Z`),
    )
  fullDay = (day: Day) =>
    this.date(day, {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
      ...(day.slice(0, 4) === this.today.slice(0, 4) ? {} : { year: 'numeric' }),
    })
  shortDay = (day: Day) =>
    this.date(day, {
      day: 'numeric',
      month: 'short',
      ...(day.slice(0, 4) === this.today.slice(0, 4) ? {} : { year: 'numeric' }),
    })
  /** "Today", "Monday" within the last week, else the date. */
  recentDay = (day: Day, weekday: 'long' | 'short' = 'long') => {
    const ago = daysBetween(day, this.today)
    if (ago === 0) return this.t.today
    if (ago === 1) return this.t.yesterday
    return ago > 1 && ago < 7 ? this.date(day, { weekday }) : this.shortDay(day)
  }
  /** The same within a sentence, where English and German write "yesterday" small. */
  recentDayInside = (day: Day) => {
    const text = this.recentDay(day)
    return daysBetween(day, this.today) < 2 ? text.toLowerCase() : text
  }
  /** "5 minutes ago", "yesterday". */
  ago = (then: Moment, now: Moment) => {
    const minutes = Math.round((Date.parse(`${now}Z`) - Date.parse(`${then}Z`)) / 60_000)
    if (minutes < 2) return this.t.justNow
    const format = new Intl.RelativeTimeFormat(this.language, { numeric: 'auto' })
    if (minutes < 60) return format.format(-minutes, 'minute')
    if (minutes < 24 * 60) return format.format(-Math.floor(minutes / 60), 'hour')
    return format.format(-Math.max(1, daysBetween(then, now)), 'day')
  }
}

const WordsContext = createContext<Words | null>(null)

export const WordsProvider = ({ words, children }: { words: Words; children: ReactNode }) => (
  <WordsContext value={words}>{children}</WordsContext>
)

export function useWords(): Words {
  const words = useContext(WordsContext)
  if (!words) throw new Error('No language yet')
  return words
}
