import type { InboxItem } from './types'

export const FILTER_PROVIDERS = ['uber', 'careem', 'didi', 'indrive'] as const
export type FilterProvider = typeof FILTER_PROVIDERS[number]
export const FILTER_KEYS = [
  'minimumFare',
  'minimumNetProfit',
  'minimumHourlyProfit',
  'minimumReturnPerKm',
  'maximumPickupKm',
  'maximumTripKm',
  'maximumDurationMinutes',
] as const
export type FilterKey = typeof FILTER_KEYS[number]

export interface FilterRule {
  enabled: boolean
  value: number
}
export type ProviderFilterSettings = Record<FilterKey, FilterRule>
export type AllProviderFilterSettings = Record<FilterProvider, ProviderFilterSettings>

const defaultsForProvider = (): ProviderFilterSettings => ({
  minimumFare: { enabled: false, value: 0 },
  minimumNetProfit: { enabled: false, value: 0 },
  minimumHourlyProfit: { enabled: false, value: 0 },
  minimumReturnPerKm: { enabled: false, value: 0 },
  maximumPickupKm: { enabled: false, value: 0 },
  maximumTripKm: { enabled: false, value: 0 },
  maximumDurationMinutes: { enabled: false, value: 0 },
})

export function defaultAllProviderFilterSettings(): AllProviderFilterSettings {
  return { uber: defaultsForProvider(), careem: defaultsForProvider(), didi: defaultsForProvider(), indrive: defaultsForProvider() }
}

export function normalizeAllProviderFilterSettings(input: unknown): AllProviderFilterSettings {
  const defaults = defaultAllProviderFilterSettings()
  if (!input || typeof input !== 'object') return defaults
  const source = input as Record<string, unknown>
  for (const provider of FILTER_PROVIDERS) {
    const providerValue = source[provider]
    if (!providerValue || typeof providerValue !== 'object') continue
    const rules = providerValue as Record<string, unknown>
    for (const key of FILTER_KEYS) {
      const rule = rules[key]
      if (!rule || typeof rule !== 'object') continue
      const candidate = rule as Record<string, unknown>
      const value = candidate.value
      const enabled = candidate.enabled
      if (typeof enabled === 'boolean' && typeof value === 'number' && Number.isFinite(value) && value >= 0) {
        defaults[provider][key] = { enabled, value }
      }
    }
  }
  return defaults
}

export function loadAllProviderFilterSettings(storage?: Pick<Storage, 'getItem'>): AllProviderFilterSettings {
  try {
    const source = storage ?? (typeof localStorage === 'undefined' ? undefined : localStorage)
    if (!source) return defaultAllProviderFilterSettings()
    const raw = source.getItem('smart-driver-filter-settings-v1')
    return raw ? normalizeAllProviderFilterSettings(JSON.parse(raw)) : defaultAllProviderFilterSettings()
  } catch {
    return defaultAllProviderFilterSettings()
  }
}

export function saveAllProviderFilterSettings(settings: AllProviderFilterSettings, storage?: Pick<Storage, 'setItem'>): boolean {
  try {
    const normalized = normalizeAllProviderFilterSettings(settings)
    const target = storage ?? (typeof localStorage === 'undefined' ? undefined : localStorage)
    if (!target) return false
    target.setItem('smart-driver-filter-settings-v1', JSON.stringify(normalized))
    if (storage === undefined) mirrorFilterSettingsToAndroid(normalized)
    return true
  } catch {
    return false
  }
}

/** Copies the filter rules to the Android capture layer so instant decisions use the same thresholds. */
function mirrorFilterSettingsToAndroid(settings: AllProviderFilterSettings): void {
  try {
    const bridge = (globalThis as { DriverAndroid?: { setOfferFilterSettings?: (json: string) => boolean } }).DriverAndroid
    bridge?.setOfferFilterSettings?.(JSON.stringify(settings))
  } catch {
    // The web app keeps working without the native bridge.
  }
}

export interface FilterDecision {
  status: 'match' | 'below' | 'incomplete'
  reasons: string[]
  checked: FilterKey[]
}

/** Missing or invalid source metrics never become zero. Each enabled rule is evaluated independently. */
export function evaluateProviderFilters(item: InboxItem, settings: ProviderFilterSettings): FilterDecision {
  const fields = item.draft.fields
  const analysis = item.draft.nativeAnalysis
  const metrics: Record<FilterKey, number | null> = {
    minimumFare: fields.fare.value,
    minimumNetProfit: analysis?.netProfit ?? null,
    minimumHourlyProfit: analysis?.hourlyProfit ?? null,
    minimumReturnPerKm: analysis?.netProfit !== null && analysis?.netProfit !== undefined && fields.distanceKm.value !== null && fields.distanceKm.value > 0
      ? analysis.netProfit / fields.distanceKm.value : null,
    maximumPickupKm: fields.pickupDistanceKm.value,
    maximumTripKm: fields.distanceKm.value,
    maximumDurationMinutes: fields.durationMinutes.value,
  }
  const reasons: string[] = []
  const checked: FilterKey[] = []
  let incomplete = false
  let below = false
  for (const key of FILTER_KEYS) {
    const rule = settings[key]
    if (!rule.enabled) continue
    checked.push(key)
    if (!Number.isFinite(rule.value) || rule.value < 0) {
      incomplete = true
      reasons.push(`${key}: invalid configured threshold`)
      continue
    }
    const metric = metrics[key]
    if (metric === null || !Number.isFinite(metric) || metric < 0) {
      incomplete = true
      reasons.push(`${key}: source data missing or invalid`)
      continue
    }
    const isBelow = key.startsWith('maximum')
      ? metric > rule.value
      : metric < rule.value
    if (isBelow) {
      below = true
      reasons.push(`${key}: ${metric} does not satisfy ${rule.value}`)
    } else {
      reasons.push(`${key}: satisfied (${metric} / ${rule.value})`)
    }
  }
  return { status: incomplete ? 'incomplete' : below ? 'below' : 'match', reasons, checked }
}
