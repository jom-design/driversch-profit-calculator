/** Status the native bridge reports for the Uber card accessibility service. */
export interface UberCardAccessStatus {
  installed: boolean
  enabledInSettings: boolean
  connected: boolean
  consented: boolean
  lastCardAt: number
  lastReason: string
}

export type UberCardAccessState = 'unknown' | 'unavailable' | 'not_enabled' | 'needs_consent' | 'enabled' | 'error'

const REASONS = ['not_started', 'not_consented', 'no_window', 'no_offer_text', 'duplicate_recent', 'submitted', 'error'] as const

/** Returns null for anything that is not a well-formed status, so the UI never guesses. */
export function parseUberCardAccessStatus(raw: unknown): UberCardAccessStatus | null {
  let value: unknown = raw
  if (typeof raw === 'string') {
    try { value = JSON.parse(raw) } catch { return null }
  }
  if (!value || typeof value !== 'object') return null
  const source = value as Record<string, unknown>
  const flags = ['installed', 'enabledInSettings', 'connected', 'consented'] as const
  if (!flags.every(key => typeof source[key] === 'boolean')) return null
  const lastCardAt = typeof source.lastCardAt === 'number' && Number.isFinite(source.lastCardAt) && source.lastCardAt >= 0
    ? source.lastCardAt : 0
  const lastReason = typeof source.lastReason === 'string' && (REASONS as readonly string[]).includes(source.lastReason)
    ? source.lastReason : 'error'
  return {
    installed: source.installed as boolean,
    enabledInSettings: source.enabledInSettings as boolean,
    connected: source.connected as boolean,
    consented: source.consented as boolean,
    lastCardAt,
    lastReason,
  }
}

/**
 * "enabled" requires Android to list the service as enabled and the service to be connected.
 * A consent flag alone is never shown as active capture.
 */
export function uberCardAccessState(status: UberCardAccessStatus | null, native: boolean): UberCardAccessState {
  if (!native) return 'unavailable'
  if (!status) return 'unknown'
  if (!status.installed) return 'unavailable'
  if (status.lastReason === 'error') return 'error'
  if (!status.enabledInSettings) return 'not_enabled'
  if (!status.connected) return 'unavailable'
  if (!status.consented) return 'needs_consent'
  return 'enabled'
}
