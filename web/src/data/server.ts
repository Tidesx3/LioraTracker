import type { Source } from './source'
import type { Api, Status } from './types'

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
  if (answer.status === 401) {
    // Signed out, here or by a month away: the same address now shows the sign-in page.
    location.reload()
    return new Promise(() => {})
  }
  if (!answer.ok) throw new Unreachable(`${path}: ${answer.status}`)
  return (await answer.json()) as Answer
}

const there = async <Answer>(answer: Promise<Answer | undefined>): Promise<Answer> => {
  const it = await answer
  if (it === undefined) throw new Unreachable()
  return it
}

function training(language: string): Api {
  const asked = new Map<string, Promise<unknown>>()
  const once = <Answer>(path: string): Promise<Answer | undefined> => {
    const before = asked.get(path)
    if (before) return before as Promise<Answer | undefined>
    const answer = ask<Answer>(`${path}?language=${language}`)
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
    progress: () => there(once('progress')),
    exercises: () => there(once('exercises')),
    exercise: (id) => once(named('exercises', id)),
    body: () => there(once('body')),
    photo: (id) => `/${named('app/photos', id)}`,
  }
}

export const server: Source = { isDemo: false, status: () => there(ask<Status>('status')), training }
