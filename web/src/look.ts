import { keep, kept } from './kept'

export type Look = 'auto' | 'light' | 'dark'

export function chosenLook(): Look {
  const chosen = kept('theme')
  return chosen === 'light' || chosen === 'dark' ? chosen : 'auto'
}

/** Light or dark for the whole page; "auto" leaves it to the device. */
export function wear(look: Look) {
  keep('theme', look === 'auto' ? null : look)
  if (look === 'auto') document.documentElement.removeAttribute('data-look')
  else document.documentElement.setAttribute('data-look', look)
}
