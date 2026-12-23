// What this browser remembers. Shown inside another page, it may not remember anything, and that's fine.

export function kept(key: string): string | null {
  try {
    return localStorage.getItem(`liora.${key}`)
  } catch {
    return null
  }
}

export function keep(key: string, value: string | null) {
  try {
    if (value === null) localStorage.removeItem(`liora.${key}`)
    else localStorage.setItem(`liora.${key}`, value)
  } catch {
    // Then it lasts as long as the page.
  }
}
