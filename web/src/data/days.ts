import type { Day } from './types'

// Days are counted in UTC, so summer time never makes one 23 hours long.
const MS = 86_400_000

export const toDate = (day: Day): Date => new Date(`${day.slice(0, 10)}T00:00:00Z`)
export const toDay = (date: Date): Day => date.toISOString().slice(0, 10)
export const plusDays = (day: Day, days: number): Day => toDay(new Date(toDate(day).getTime() + days * MS))
export const daysBetween = (from: Day, to: Day): number =>
  Math.round((toDate(to).getTime() - toDate(from).getTime()) / MS)

/** The first day of [day]'s week, for weeks that start on [startsOn] (1 for Monday to 7 for Sunday). */
export const weekStart = (day: Day, startsOn = 1): Day => plusDays(day, -((toDate(day).getUTCDay() - startsOn + 7) % 7))
export const monthOf = (day: Day): string => day.slice(0, 7)
export const plusMonths = (month: string, months: number): string => {
  const date = new Date(`${month}-01T00:00:00Z`)
  date.setUTCMonth(date.getUTCMonth() + months)
  return monthOf(toDay(date))
}
