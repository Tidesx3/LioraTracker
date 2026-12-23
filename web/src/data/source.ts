import type { Api, Changed, Refusal, Status } from './types'

/** Where the training comes from: the server, or made up to look at the design. */
export interface Source {
  isDemo: boolean
  status(): Promise<Status>
  /** What the pages ask, with exercises named in [language]. Whatever it answered, it answers again. */
  training(language: 'en' | 'de'): Api
  /** Changes something, or throws a [Declined]. [where] is what agents call it, as "do/delete_routine". */
  change(where: string, what: object, language: 'en' | 'de'): Promise<Changed>
}

/** Something wasn't done: the server had a reason, didn't answer, wants a sign-in, or there's only the demo. */
export class Declined extends Error {
  constructor(
    readonly why: Refusal | 'lost' | 'signed_out' | 'demo',
    message = '',
  ) {
    super(message)
  }
}
