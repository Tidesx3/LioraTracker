import type { Api, Status } from './types'

/** Where the training comes from: the server, or made up to look at the design. */
export interface Source {
  isDemo: boolean
  status(): Promise<Status>
  /** What the pages ask, with exercises named in [language]. Whatever it answered, it answers again. */
  training(language: 'en' | 'de'): Api
}
