import type { InboxItem } from './types'
import { FILTER_PROVIDERS, evaluateProviderFilters, type AllProviderFilterSettings, type FilterProvider } from './offerFilterSettings.ts'

/**
 * Counts for one provider. "captured" means an offer was saved to the inbox. "analyzed" means the
 * profit engine produced a result. "confirmed" means the driver accepted it in the app, which is not
 * the same as a completed trip; completed trips are not tracked here.
 */
export interface ProviderOfferStats {
  captured: number
  analyzed: number
  matched: number
  below: number
  incomplete: number
  unfiltered: number
  confirmed: number
  rejected: number
}

export type OfferStatsKey = FilterProvider | 'unknown'

export interface OfferSummary {
  total: number
  skippedInvalidDate: number
  completedTripsTracked: false
  byProvider: Record<OfferStatsKey, ProviderOfferStats>
}

export interface OfferRange {
  fromIso: string
  toIso: string
}

const emptyStats = (): ProviderOfferStats => ({
  captured: 0, analyzed: 0, matched: 0, below: 0, incomplete: 0, unfiltered: 0, confirmed: 0, rejected: 0,
})

/**
 * Summarises inbox offers inside a half-open time range [fromIso, toIso). Each provider uses only its own
 * filter settings, and missing data is counted as incomplete, never as zero or as a match.
 */
export function summarizeOffers(
  items: readonly InboxItem[],
  settings: AllProviderFilterSettings,
  range: OfferRange,
): OfferSummary {
  const from = Date.parse(range.fromIso)
  const to = Date.parse(range.toIso)
  const byProvider = {
    uber: emptyStats(), careem: emptyStats(), didi: emptyStats(), indrive: emptyStats(), unknown: emptyStats(),
  } as Record<OfferStatsKey, ProviderOfferStats>
  let total = 0
  let skippedInvalidDate = 0

  for (const item of items) {
    const created = Date.parse(item.createdAt)
    if (!Number.isFinite(created) || !Number.isFinite(from) || !Number.isFinite(to)) {
      skippedInvalidDate += 1
      continue
    }
    if (created < from || created >= to) continue
    total += 1

    const provider = item.draft.provider
    const key: OfferStatsKey = (FILTER_PROVIDERS as readonly string[]).includes(provider) ? provider as FilterProvider : 'unknown'
    const stats = byProvider[key]
    stats.captured += 1
    if (item.status === 'confirmed' || item.status === 'transferred') stats.confirmed += 1
    if (item.status === 'rejected' || item.status === 'dismissed') stats.rejected += 1

    if (item.draft.nativeAnalysis === undefined) continue
    stats.analyzed += 1
    if (key === 'unknown') {
      stats.unfiltered += 1
      continue
    }
    const decision = evaluateProviderFilters(item, settings[key])
    if (decision.checked.length === 0) stats.unfiltered += 1
    else if (decision.status === 'match') stats.matched += 1
    else if (decision.status === 'below') stats.below += 1
    else stats.incomplete += 1
  }

  return { total, skippedInvalidDate, completedTripsTracked: false, byProvider }
}
