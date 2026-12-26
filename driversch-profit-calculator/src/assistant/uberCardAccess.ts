/** Status the native bridge reports for the Uber card accessibility service. */
export interface UberCardAccessStatus {
  installed: boolean
  enabledInSettings: boolean
  connected: boolean
  consented: boolean
  lastCardAt: number
  lastReason: string
  /** Optional diagnostics from newer native builds. Counts and codes only, never card text. */
  diagnosis?: string
  eventsFromUber?: number
  lastEventType?: string
  lastWindowCount?: number
  lastNodeCount?: number
  lastLineCount?: number
  lastTruncated?: boolean
  lastOutcome?: string
}

export type UberCardAccessState = 'unknown' | 'unavailable' | 'not_enabled' | 'needs_consent' | 'enabled' | 'error'

const REASONS = ['not_started', 'not_consented', 'no_window', 'empty_tree', 'no_offer_text', 'no_fare', 'duplicate_recent', 'submitted', 'error'] as const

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
  const num = (key: string) => typeof source[key] === 'number' && Number.isFinite(source[key] as number) ? source[key] as number : undefined
  const str = (key: string) => typeof source[key] === 'string' ? source[key] as string : undefined
  const parsed: UberCardAccessStatus = {
    installed: source.installed as boolean,
    enabledInSettings: source.enabledInSettings as boolean,
    connected: source.connected as boolean,
    consented: source.consented as boolean,
    lastCardAt,
    lastReason,
    diagnosis: str('diagnosis'),
    eventsFromUber: num('eventsFromUber'),
    lastEventType: str('lastEventType'),
    lastWindowCount: num('lastWindowCount'),
    lastNodeCount: num('lastNodeCount'),
    lastLineCount: num('lastLineCount'),
    lastTruncated: typeof source.lastTruncated === 'boolean' ? source.lastTruncated : undefined,
    lastOutcome: str('lastOutcome'),
  }
  return Object.fromEntries(Object.entries(parsed).filter(([, value]) => value !== undefined)) as UberCardAccessStatus
}

/** Stage codes from UberCaptureDiagnostics.diagnose, in the order the path runs. */
export type UberCaptureDiagnosis = 'not_enabled' | 'not_connected' | 'not_consented' | 'no_events' | 'no_window'
  | 'stored_not_listed' | 'stale_component'
  | 'empty_tree' | 'parser_no_offer' | 'fare_not_found' | 'processor_not_relevant' | 'extracted' | 'waiting_for_processor'
  | 'waiting_for_card' | 'processor_other'

export function diagnosisCode(status: UberCardAccessStatus | null): UberCaptureDiagnosis | null {
  const raw = status?.diagnosis
  if (!raw) return null
  const known: UberCaptureDiagnosis[] = ['not_enabled', 'stored_not_listed', 'stale_component', 'not_connected', 'not_consented', 'no_events', 'no_window',
    'empty_tree', 'parser_no_offer', 'fare_not_found', 'processor_not_relevant', 'extracted', 'waiting_for_processor', 'waiting_for_card']
  if ((known as string[]).includes(raw)) return raw as UberCaptureDiagnosis
  return raw.startsWith('processor_') ? 'processor_other' : null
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
