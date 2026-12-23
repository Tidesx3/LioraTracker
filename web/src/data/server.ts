import { Declined, type Source } from './source'
import type { Api, Changed, Refused, Status } from './types'

/** The server couldn't be asked, or couldn't answer. */
export class Unreachable extends Error {}

/** Asks for [path]; undefined when there's nothing there. */
async function ask<Answer>(path: string): Promise<Answer | undefined> {
  let answer: Response
  try {
    answer = await fetch(`/app/${path}`)
  } catch {
    throw new Unreachable(path)
  }
  if (answer.status === 404) return undefined
  if (answer.status === 401) return signIn()
  if (!answer.ok) throw new Unreachable(`${path}: ${answer.status}`)
  return (await answer.json()) as Answer
}

/** Signed out, here or by a month away: the same address now shows the sign-in page. */
function signIn(): Promise<never> {
  location.reload()
  return new Promise(() => {})
}

async function change(where: string, what: object, language: string): Promise<Changed> {
  let answer: Response
  try {
    answer = await fetch(`/app/${where}?language=${language}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(what),
    })
  } catch {
    throw new Declined('lost')
  }
  if (answer.ok) return (await answer.json()) as Changed
  // What's typed on the page is worth more than an answer: it isn't taken away to sign in.
  if (answer.status === 401) throw new Declined('signed_out')
  const { why, message } = (await answer.json().catch(() => ({}))) as Partial<Refused>
  throw new Declined(why ?? 'other', message)
}

const there = async <Answer>(answer: Promise<Answer | undefined>): Promise<Answer> => {
  const it = await answer
  if (it === undefined) throw new Unreachable()
  return it
}

function training(language: string): Api {
  const asked = new Map<string, Promise<unknown>>()
  const now = <Answer>(path: string, more: Record<string, string> = {}) =>
    ask<Answer>(`${path}?${new URLSearchParams({ language, ...more })}`)
  const once = <Answer>(path: string): Promise<Answer | undefined> => {
    const before = asked.get(path)
    if (before) return before as Promise<Answer | undefined>
    const answer = now<Answer>(path)
    asked.set(path, answer)
    // What went wrong may work the next time.
    answer.catch(() => asked.delete(path))
    return answer
  }
  const named = (path: string, id: string) => `${path}/${encodeURIComponent(id)}`
  return {
    overview: () => there(once('overview')),
    history: () => there(once('workouts')),
    workout: (id) => once(named('workouts', id)),
    workoutDraft: (id) => once(`${named('workouts', id)}/draft`),
    newWorkout: (routine) => now('new-workout', routine ? { routine } : {}),
    routines: () => there(once('routines')),
    routine: (id) => once(named('routines', id)),
    progress: () => there(once('progress')),
    exercises: () => there(once('exercises')),
    found: (text) => there(now('exercises/search', { for: text })),
    exercise: (id) => once(named('exercises', id)),
    lastSets: (exercise, routine) => now(`${named('exercises', exercise)}/last-sets`, routine ? { routine } : {}),
    warmups: (exercise, weight) => now(`${named('exercises', exercise)}/warmups`, { weight: String(weight) }),
    body: () => there(once('body')),
    photo: (id) => `/${named('app/photos', id)}`,
    server: () => there(now('server')),
  }
}

export const server: Source = { isDemo: false, status: () => there(ask<Status>('status')), training, change }
