export type Attempt = { at: number; success: boolean }
const limit = 50

export function readAttempts(value: unknown): Attempt[] {
  if (!Array.isArray(value)) return []
  return value.filter(a => a && Number.isSafeInteger(a.at) && a.at > 0 &&
    a.at <= 8.64e15 && typeof a.success === 'boolean').slice(0, limit)
}

export function recordAttempt(previous: Attempt[], success: boolean, at = Date.now()) {
  return [{ at, success }, ...previous].slice(0, limit)
}

export function progress(attempts: Attempt[]) {
  const recent = attempts.slice(0, 5)
  return { count: recent.length, hits: recent.filter(a => a.success).length }
}
