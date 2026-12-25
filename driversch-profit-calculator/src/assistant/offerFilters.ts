import type { InboxItem } from './types'

export interface OfferFilterCriteria {
  minimumFare: number | null
  maximumPickupKm: number | null
  minimumNetProfit: number | null
}

export type OfferFilterResult = 'match' | 'below' | 'incomplete'

/** A filter is advisory only. Missing source data is never replaced with zero. */
export function classifyOfferAgainstFilters(item: InboxItem, criteria: OfferFilterCriteria): OfferFilterResult {
  const { minimumFare, maximumPickupKm, minimumNetProfit } = criteria
  const values = [minimumFare, maximumPickupKm, minimumNetProfit]
  if (values.some(value => value !== null && (!Number.isFinite(value) || value < 0))) return 'incomplete'

  const fare = item.draft.fields.fare.value
  const pickupKm = item.draft.fields.pickupDistanceKm.value
  const netProfit = item.draft.nativeAnalysis?.netProfit ?? null

  if ((minimumFare !== null && fare === null) ||
      (maximumPickupKm !== null && pickupKm === null) ||
      (minimumNetProfit !== null && netProfit === null)) return 'incomplete'

  if ((minimumFare !== null && fare! < minimumFare) ||
      (maximumPickupKm !== null && pickupKm! > maximumPickupKm) ||
      (minimumNetProfit !== null && netProfit! < minimumNetProfit)) return 'below'

  return 'match'
}
