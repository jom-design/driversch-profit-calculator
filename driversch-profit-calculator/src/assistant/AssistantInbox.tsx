import { useEffect, useMemo, useState } from 'react'
import { AlertCircle, Archive, Check, ChevronDown, CircleHelp, ClipboardPaste, ShieldAlert, Trash2, X } from 'lucide-react'
import { createInboxItem, markInboxParsed, requestInboxReview, updateInboxDraft, confirmInboxItem, rejectInboxItem, hasRequiredReviewData, deleteInboxItem, setInboxFieldReviewed } from './inbox'
import { parseRideOffer } from './parser'
import { summarizeOffers, type OfferStatsKey } from './offerStats'
import { defaultAllProviderFilterSettings, evaluateProviderFilters, FILTER_PROVIDERS, loadAllProviderFilterSettings, saveAllProviderFilterSettings, type FilterProvider } from './offerFilterSettings'
import type { InboxItem, NativeProfitabilityPreview, RideOfferDraft, RideProvider } from './types'
import { analysisTone, missingFieldLabels, RECOMMENDATION_LABELS, userDefaultLabels } from './nativeAnalysis.ts'
import { detectBrowserCapabilities, type BrowserRuntimeLike } from '../platform/browserCapabilities'
import AndroidNotificationPanel from './AndroidNotificationPanel'
import UberCardAccessPanel from './UberCardAccessPanel'
import NumericInput from '../components/NumericInput'
import { acceptNativeNotification, type NativeNotificationPayload } from './notificationBridge'
import './assistant-inbox.css'
import { t, translateMessage, type TranslationKey } from '../lib/i18n'

interface Props {
  locale: 'ar' | 'en'
  items: InboxItem[]
  onChange: (items: InboxItem[]) => void | Promise<boolean>
  onTransfer: (item: InboxItem) => void
}

const providerLabels: Record<RideProvider, string> = {
  uber: 'Uber', careem: 'Careem', didi: 'DiDi', indrive: 'inDrive', unknown: 'غير محدد'
}
const statusLabels: Record<InboxItem['status'], string> = {
  received: 'وصل حديثًا', parsed: 'تم التحليل', 'needs-review': 'في انتظار المراجعة',
  confirmed: 'تم التأكيد', rejected: 'مرفوض', dismissed: 'محذوف', 'parse-error': 'تعذر التحليل', transferred: 'تم النقل للحاسبة'
}
const fieldLabels: Record<'fare' | 'distanceKm' | 'pickupDistanceKm' | 'durationMinutes', string> = {
  fare: 'الأجرة المعروضة', distanceKm: 'مسافة الرحلة بالراكب',
  pickupDistanceKm: 'مسافة الوصول للراكب', durationMinutes: 'المدة المتوقعة'
}
const formatValue = (field: keyof typeof fieldLabels, value: number | null, locale: 'ar' | 'en') => {
  if (value === null) return t('غير متوفر', locale)
  if (field === 'fare') return `${value.toLocaleString(locale==='ar'?'ar-EG':'en-EG')} ${t('جنيه', locale)}`
  if (field === 'durationMinutes') return `${value.toLocaleString(locale==='ar'?'ar-EG':'en-EG')} ${t('دقيقة', locale)}`
  return `${value.toLocaleString(locale==='ar'?'ar-EG':'en-EG')} ${t('كم', locale)}`
}
const newId = () => globalThis.crypto?.randomUUID?.() ?? `offer-${Date.now()}-${Math.random().toString(36).slice(2)}`

/** Result card. Net profit is the headline; every unknown value is shown as unavailable. */
function NativeAnalysisCard({ analysis, locale }: { analysis: NativeProfitabilityPreview; locale: 'ar' | 'en' }) {
  const tone = analysisTone(analysis)
  const missing = missingFieldLabels(analysis)
  const fromDefaults = userDefaultLabels(analysis)
  const money = (value: number | null) => value === null
    ? t('غير متاح', locale)
    : `${value.toLocaleString(locale === 'ar' ? 'ar-EG' : 'en-EG', { maximumFractionDigits: 2 })} ${t('جنيه', locale)}`
  const headline = tone === 'insufficient' ? t('البيانات غير كافية لحساب صافي الربح', locale) : money(analysis.netProfit)
  const recommendation = t(RECOMMENDATION_LABELS[analysis.recommendation] as TranslationKey, locale)
  return (
    <section className={`inbox-native-analysis tone-${tone}`} aria-live="polite" data-tone={tone}>
      <strong>{t('تحليل الربحية (تقدير)', locale)}</strong>
      <div className="inbox-net-profit">
        <span>{t('صافي الربح المقدّر', locale)}</span>
        <b>{headline}</b>
      </div>
      <span className="inbox-recommendation">{t('التوصية', locale)}: {recommendation}</span>
      {fromDefaults.length > 0 && <p className="inbox-user-defaults">{t('قيم من إعداداتك الافتراضية (لم تأتِ من الإشعار)', locale)}: {fromDefaults.map(label => t(label as TranslationKey, locale)).join('، ')}</p>}
      {!analysis.payloadVerified && <p className="inbox-unverified">{t('صيغة إشعارات هذا التطبيق غير مؤكدة بعد؛ راجع الأرقام داخل تطبيق السائق قبل القرار.', locale)}</p>}
      <div className="inbox-native-analysis-grid">
        <span>{t('الربح بالساعة', locale)}<b>{money(analysis.hourlyProfit)}</b></span>
        <span>{t('التكلفة المتوقعة', locale)}<b>{money(analysis.totalCost)}</b></span>
        <span>{t('الأجرة المطلوبة للهدف', locale)}<b>{money(analysis.requiredFare)}</b></span>
        {analysis.partialCost !== null && <span>{t('تكلفة جزئية (بدون مسافة العودة)', locale)}<b>{money(analysis.partialCost)}</b></span>}
      </div>
      {missing.length > 0 && <p className="inbox-missing">{t('بيانات ناقصة', locale)}: {missing.map(label => t(label as TranslationKey, locale)).join('، ')}</p>}
      <p>{translateMessage(analysis.reason, locale)}</p>
    </section>
  )
}

export default function AssistantInbox({ items, onChange, onTransfer, locale }: Props) {
  const [sourceText, setSourceText] = useState('')
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [error, setError] = useState('')
  const [filterProvider, setFilterProvider] = useState<FilterProvider>('uber')
  const [filterSettings, setFilterSettings] = useState(loadAllProviderFilterSettings)
  useEffect(() => { saveAllProviderFilterSettings(filterSettings) }, [filterSettings])
  const capabilities = detectBrowserCapabilities(window as unknown as BrowserRuntimeLike)
  const selected = useMemo(() => items.find(item => item.id === selectedId) ?? null, [items, selectedId])
  const active = items.filter(item => item.status !== 'dismissed' && item.status !== 'rejected' && item.status !== 'transferred')
  const updateFilterRule = (provider: FilterProvider, key: keyof typeof filterSettings.uber, patch: Partial<{ enabled: boolean; value: number }>) => {
    setFilterSettings(current => ({
      ...current,
      [provider]: { ...current[provider], [key]: { ...current[provider][key], ...patch } }
    }))
  }
  const filterDecisionFor = (item: InboxItem) => {
    if (item.draft.provider === 'unknown') return { status: 'incomplete' as const, reasons: ['مصدر التطبيق غير محدد'], checked: [] }
    return evaluateProviderFilters(item, filterSettings[item.draft.provider as FilterProvider])
  }
  const classifyOffer = (item: InboxItem) => filterDecisionFor(item).status
  const weeklySummary = useMemo(() => {
    const toIso = new Date().toISOString()
    const fromIso = new Date(Date.now() - 7 * 24 * 60 * 60 * 1000).toISOString()
    return summarizeOffers(items, filterSettings, { fromIso, toIso })
  }, [items, filterSettings])
  const summaryProviders: OfferStatsKey[] = ['uber', 'careem', 'didi', 'indrive', 'unknown']
  const summaryLabel = (key: OfferStatsKey) => {
    if (key === 'unknown') return t('مصدر غير محدد', locale)
    if (key === 'uber') return 'Uber Driver'
    if (key === 'careem') return 'Careem Captain'
    if (key === 'didi') return 'DiDi Driver'
    return 'inDrive'
  }
  const filterReasonLabels: Record<string, string> = {
    minimumFare: 'الأجرة الدنيا', minimumNetProfit: 'صافي الربح الأدنى',
    minimumHourlyProfit: 'الربح بالساعة الأدنى', minimumReturnPerKm: 'العائد لكل كم',
    maximumPickupKm: 'مسافة الوصول القصوى', maximumTripKm: 'مسافة الرحلة القصوى',
    maximumDurationMinutes: 'مدة الرحلة القصوى'
  }
  const filterReasonText = (item: InboxItem) => {
    const decision = filterDecisionFor(item)
    if (decision.reasons.length === 0) return 'لا توجد شروط مفعلة لهذا التطبيق'
    return decision.reasons.slice(0, 2).map(reason => {
      const [key, ...detail] = reason.split(':')
      return `${filterReasonLabels[key] ?? key}: ${detail.join(':').trim()}`
    }).join(' — ')
  }
  const matchingOffers = active.filter(item => classifyOffer(item) === 'match')
  const addOffer = () => {
    const text = sourceText.trim()
    if (!text) { setError('الصق نص إشعار أو تفاصيل العرض أولًا.' as TranslationKey); return }
    try {
      const draft = parseRideOffer({ text, source: 'manual' })
      const now = new Date()
      const item = requestInboxReview(markInboxParsed(createInboxItem(draft, newId(), now), now), now)
      onChange([item, ...items])
      setSelectedId(item.id)
      setSourceText('')
      setError('')
    } catch {
      const now = new Date()
      const failed: InboxItem = {
        id: newId(), status: 'parse-error',
        draft: {
          provider: 'unknown', providerConfidence: 0, source: 'manual', rawText: text,
          fields: {
            fare: emptyField(), distanceKm: emptyField(), durationMinutes: emptyField(),
            pickupDistanceKm: emptyField(), currency: { ...emptyField<'EGP'>(), value: null }
          },
          warnings: [t('تعذر تحليل النص. يمكنك إدخال البيانات يدويًا.', locale)], createdAt: now.toISOString()
        },
        createdAt: now.toISOString(), updatedAt: now.toISOString(), reviewedFields: []
      }
      onChange([failed, ...items]); setSelectedId(failed.id); setError('')
    }
  }
  const update = (item: InboxItem, draft: RideOfferDraft) =>
    onChange(items.map(current => current.id === item.id ? updateInboxDraft(current, draft) : current))
  const setManualField = (item: InboxItem, field: 'fare' | 'distanceKm' | 'pickupDistanceKm' | 'durationMinutes', value: number | null) => {
    if (value !== null && (!Number.isFinite(value) || value < 0)) return
    const evidence = value === null ? [] : [{ text: '__manual_review__', start: 0, end: 0 }]
    const draft: RideOfferDraft = {
      ...item.draft,
      fields: { ...item.draft.fields, [field]: {
        value, confidence: value === null ? 0 : 1, evidence,
        status: value === null ? 'missing' : 'candidate'
      }}
    }
    const corrected = updateInboxDraft(item, draft)
    onChange(items.map(current => current.id === item.id ? setInboxFieldReviewed(corrected, field, false) : current))
  }
  const setProvider = (item: InboxItem, provider: RideProvider) =>
    update(item, { ...item.draft, provider, providerConfidence: provider === 'unknown' ? 0 : 1 })
  const setFieldReviewed = (item: InboxItem, field: 'fare' | 'pickupDistanceKm' | 'distanceKm' | 'durationMinutes', checked: boolean) =>
    onChange(items.map(current => current.id === item.id ? setInboxFieldReviewed(current, field, checked) : current))
  const confirm = (item: InboxItem) => {
    const next = confirmInboxItem(item, item.reviewedFields ?? [])
    if (next.status !== 'confirmed') { setError('لا يمكن التأكيد قبل إدخال الأجرة والمسافة والمدة ومراجعتها.' as TranslationKey); return }
    onChange(items.map(current => current.id === item.id ? next : current))
    setError('')
  }
  const reject = (item: InboxItem) => {
    if (!window.confirm(t('هل تريد رفض هذا العرض؟ سيظل ظاهرًا في العناصر المرفوضة.', locale))) return
    onChange(items.map(current => current.id === item.id ? rejectInboxItem(current) : current))
    setSelectedId(null)
  }
  const remove = (item: InboxItem) => {
    if (!window.confirm(t('حذف العرض من صندوق الوارد؟ لا يمكن التراجع عن الحذف.', locale))) return
    onChange(deleteInboxItem(items, item.id))
    setSelectedId(null)
  }
  const importNativeNotifications = async (payloads: NativeNotificationPayload[]): Promise<boolean> => {
    const seen = new Set(items.map(item => item.id))
    const next = [...items]
    for (const payload of payloads) {
      const item = acceptNativeNotification(payload, seen)
      if (item) next.unshift(item)
    }
    if (next.length === items.length) return true
    const saved = await onChange(next)
    return saved !== false
  }
  const transfer = (item: InboxItem) => {
    if (item.status !== 'confirmed') { setError('أكد العرض بعد مراجعته قبل نقله للحاسبة.' as TranslationKey); return }
    onTransfer(item)
  }

  return <section className="panel assistant-inbox" dir={locale === 'ar' ? 'rtl' : 'ltr'} aria-labelledby="inbox-title">
    <div className="panel-head">
      <div><span className="eyebrow">{t('مراجعة قبل الحساب', locale)}</span><h2 id="inbox-title"><Archive/> {t('صندوق الرحلات الملتقطة', locale)}</h2>
        <p>{t('العروض هنا لا تُحفظ في سجل الرحلات ولا تُرسل للحاسبة إلا بعد تأكيدك.', locale)}</p></div>
      <span className="inbox-count" aria-label={`${t('عدد العروض', locale)} ${active.length}`}>{active.length} {t('عرض', locale)}</span>
    </div>

    <AndroidNotificationPanel onImport={importNativeNotifications} locale={locale} />
    <UberCardAccessPanel locale={locale} />

    <section className="offer-summary" aria-label={t('ملخص العروض للأسبوع الأخير', locale)}>
      <div className="offer-filter-head">
        <div><strong>{t('ملخص العروض للأسبوع الأخير', locale)}</strong><small>{t('الملخص يعد العروض المحفوظة فقط، ولا يشمل الرحلات المكتملة لأن التطبيق لا يسجلها.', locale)}</small></div>
        <span className="offer-filter-count">{weeklySummary.total} {t('عرض', locale)}</span>
      </div>
      {weeklySummary.total === 0 ? <p className="offer-filter-note">{t('لا توجد عروض محفوظة في الأسبوع الأخير.', locale)}</p> : (
        <div className="offer-summary-scroll" tabIndex={0} role="region" aria-label={t('ملخص العروض للأسبوع الأخير', locale)}><table className="offer-summary-table">
          <thead><tr><th>{t('المصدر', locale)}</th><th>{t('ملتقطة', locale)}</th><th>{t('محللة', locale)}</th><th>{t('مطابقة', locale)}</th><th>{t('خارج الشروط', locale)}</th><th>{t('بيانات ناقصة', locale)}</th><th>{t('أكدها السائق', locale)}</th><th>{t('رفضها السائق', locale)}</th></tr></thead>
          <tbody>{summaryProviders.filter(key => weeklySummary.byProvider[key].captured > 0).map(key => {
            const row = weeklySummary.byProvider[key]
            return <tr key={key}><th scope="row">{summaryLabel(key)}</th><td>{row.captured}</td><td>{row.analyzed}</td><td>{row.matched}</td><td>{row.below}</td><td>{row.incomplete}</td><td>{row.confirmed}</td><td>{row.rejected}</td></tr>
          })}</tbody>
        </table></div>
      )}
    </section>

    <section className="offer-filter" aria-label={t('فلتر عروض الرحلات', locale)}>
      <div className="offer-filter-head">
        <div><strong>{t('فلتر العروض قبل ما تراجعها', locale)}</strong><small>{t('الفلتر لا يقبل أو يرفض الرحلة؛ هو ترتيب وتقييم إرشادي فقط.', locale)}</small></div>
        <span className="offer-filter-count">{matchingOffers.length} {t('مطابق للشروط', locale)}</span>
      </div>
      <label className="offer-filter-provider">{t('إعدادات فلاتر التطبيق', locale)}
        <select value={filterProvider} onChange={event => setFilterProvider(event.target.value as FilterProvider)}>
          {FILTER_PROVIDERS.map(provider => <option key={provider} value={provider}>{provider === 'uber' ? 'Uber Driver' : provider === 'careem' ? 'Careem Captain' : provider === 'didi' ? 'DiDi Driver' : 'inDrive'}</option>)}
        </select>
      </label>
      <div className="offer-filter-fields">
        {([
          ['minimumFare', 'الحد الأدنى للأجرة', 'جنيه'],
          ['minimumNetProfit', 'الحد الأدنى لصافي الربح', 'جنيه'],
          ['minimumHourlyProfit', 'الحد الأدنى للربح في الساعة', 'جنيه/ساعة'],
          ['minimumReturnPerKm', 'الحد الأدنى لصافي الربح لكل كم من مسافة الرحلة', 'جنيه/كم'],
          ['maximumPickupKm', 'أقصى مسافة للوصول للراكب', 'كم'],
          ['maximumTripKm', 'أقصى مسافة للرحلة', 'كم'],
          ['maximumDurationMinutes', 'أقصى مدة للرحلة', 'دقيقة']
        ] as const).map(([key, label, unit]) => {
          const rule = filterSettings[filterProvider][key]
          return <label className="offer-filter-rule" key={key}>
            <span>{t(label, locale)} ({unit})</span>
            <span className="offer-filter-rule-controls">
              <input type="checkbox" checked={rule.enabled} onChange={event => updateFilterRule(filterProvider, key, { enabled: event.target.checked })} aria-label={label} />
              <NumericInput allowEmpty value={rule.value} onValueChange={value => updateFilterRule(filterProvider, key, { value: value ?? 0 })} />
            </span>
          </label>
        })}
      </div>
      <p className="offer-filter-note">{t('لو بيانات الشرط غير موجودة، سيظهر العرض كبيانات غير كافية بدل تخمينها. صافي الربح لا يظهر إلا إذا اكتملت إعداداتك وبيانات العرض.', locale)}</p>
    </section>

    <div className="inbox-capabilities" aria-label={t('قدرات المتصفح الحالية', locale)}>
      <span>{t('رفع الصور: متاح', locale)}</span>
      <span>{t('الميكروفون:', locale)} {capabilities.microphone ? t('واجهة API متاحة بعد الإذن', locale) : t('غير مدعوم', locale)}</span>
      <span>{t('التعرف الصوتي:', locale)} {capabilities.speechRecognition ? t('مدعوم', locale) : t('غير مدعوم', locale)}</span>
      <span>{t('مشاركة الشاشة:', locale)} {capabilities.screenCapture ? t('واجهة API متاحة بعد الإذن', locale) : t('غير مدعوم', locale)}</span>
    </div>

    <div className="inbox-capture">
      <label htmlFor="ride-offer-text">{t('إضافة عرض يدويًا أو لصق نص إشعار', locale)}</label>
      <textarea id="ride-offer-text" dir="auto" rows={3} value={sourceText} onChange={event => setSourceText(event.target.value)}
        placeholder={t('الصق نص العرض هنا… مثال: inDrive — القبول مقابل 165 جنيه — 22 كم — 40 دقيقة', locale)} />
      <div className="inbox-capture-actions"><small>{t('المتصفح لا يستطيع قراءة إشعارات تطبيقات Android الأخرى تلقائيًا.', locale)}</small>
        <button className="primary-btn" type="button" onClick={addOffer}><ClipboardPaste size={16}/> {t('تحليل وإضافة للإنبوكس', locale)}</button></div>
      {error && <p className="inbox-error" role="alert"><AlertCircle size={15}/>{error ? t(error as TranslationKey, locale) : ''}</p>}
    </div>

    <div className="inbox-layout">
      <div className="inbox-list" aria-label={t('قائمة العروض', locale)}>
        {items.length === 0 ? <div className="empty-state"><Archive size={34}/><strong>{t('صندوق الوارد فارغ', locale)}</strong>
          <p>{t('الصق نص عرض رحلة في الأعلى لبدء المراجعة. لا توجد بيانات تجريبية محفوظة.', locale)}</p></div> :
          items.map(item => <button type="button" key={item.id} className={`inbox-row ${selectedId === item.id ? 'is-selected' : ''}`}
            onClick={() => { setSelectedId(item.id); setError('') }}>
            <span className="inbox-row-top"><strong>{t(providerLabels[item.draft.provider] as TranslationKey, locale)}</strong><span className={`inbox-status status-${item.status}`}>{t(statusLabels[item.status] as TranslationKey, locale)}</span></span>
            <span>{formatValue('fare', item.draft.fields.fare.value, locale)} · {formatValue('distanceKm', item.draft.fields.distanceKm.value, locale)}</span>
            <small className={`offer-filter-result filter-${classifyOffer(item)}`}>{t(classifyOffer(item) === 'match' ? 'مطابق للشروط' : classifyOffer(item) === 'below' ? 'خارج شروط الفلتر' : 'بيانات غير كافية للفلتر', locale)}</small>
            <small className="offer-filter-reason">{filterReasonText(item)}</small>
            <small>{new Date(item.createdAt).toLocaleString(locale==='ar'?'ar-EG':'en-EG')}</small>
          </button>)}
      </div>

      <div className="inbox-detail">
        {!selected ? <div className="inbox-hint"><CircleHelp size={30}/><strong>{t('اختار عرض من القائمة', locale)}</strong><span>{t('هتظهر هنا تفاصيل الاستخراج والمراجعة.', locale)}</span></div> :
          <div className="inbox-review">
            <div className="inbox-review-head"><div><span className="eyebrow">{t('تفاصيل العرض', locale)}</span><h3>{t(providerLabels[selected.draft.provider] as TranslationKey, locale)}</h3></div>
              <span className={`inbox-status status-${selected.status}`}>{t(statusLabels[selected.status] as TranslationKey, locale)}</span></div>
            <label className="inbox-field"><span>{t('تطبيق النقل', locale)}</span><select value={selected.draft.provider} disabled={selected.status === 'confirmed' || selected.status === 'rejected' || selected.status === 'transferred'}
              onChange={event => setProvider(selected, event.target.value as RideProvider)}>
              <option value="unknown">{t('غير محدد — اختر يدويًا', locale)}</option><option value="uber">Uber</option><option value="careem">Careem</option><option value="didi">DiDi</option><option value="indrive">inDrive</option>
            </select></label>
            {selected.draft.nativeAnalysis && <NativeAnalysisCard analysis={selected.draft.nativeAnalysis} locale={locale} />}
            <div className="inbox-fields">
              {(['fare', 'pickupDistanceKm', 'distanceKm', 'durationMinutes'] as const).map(field => {
                const candidate = selected.draft.fields[field]
                const needsReview = candidate.value === null || candidate.confidence < 0.85 || candidate.status !== 'candidate'
                return <div className={`inbox-field ${needsReview ? 'needs-review' : ''}`} key={field}>
                  <span id={`inbox-field-label-${selected.id}-${field}`}>{t(fieldLabels[field] as TranslationKey, locale)} {needsReview && <b>{t('مطلوب مراجعة', locale)}</b>}</span>
                  <div className="inbox-input"><NumericInput allowEmpty aria-labelledby={`inbox-field-label-${selected.id}-${field}`} value={candidate.value}
                    disabled={selected.status === 'confirmed' || selected.status === 'rejected' || selected.status === 'transferred'}
                    onValueChange={value => setManualField(selected, field, value)} placeholder={t('أدخل القيمة', locale)}/>
                    <small>{field === 'fare' ? t('جنيه', locale) : field === 'durationMinutes' ? t('دقيقة', locale) : t('كم', locale)}</small></div>
                  <label className="inbox-reviewed"><input type="checkbox" checked={(selected.reviewedFields ?? []).includes(field)} disabled={selected.status === 'confirmed' || selected.status === 'rejected' || selected.status === 'transferred'} onChange={event => setFieldReviewed(selected, field, event.target.checked)}/> {t('راجعت هذه القيمة وأؤكدها', locale)}</label>
                  <small className="inbox-confidence">{t('الثقة:', locale)} {Math.round(candidate.confidence * 100)}% · {candidate.evidence.length ? t('الدليل:', locale) + ' ' + candidate.evidence.map(e => e.text === '__manual_review__' || e.text === 'تم الإدخال أو التصحيح يدويًا' ? t('تم الإدخال أو التصحيح يدويًا', locale) : e.text).join('، ') : t('لا يوجد دليل مستخرج', locale)}</small>
                </div>
              })}
            </div>
            <div className="inbox-source"><strong>{t('مصدر البيانات', locale)}</strong><span>{selected.draft.source === 'notification' ? t('إشعار مستلم من جسر Android', locale) : selected.draft.source === 'screenshot' ? t('صورة شاشة', locale) : t('إدخال أو لصق يدوي', locale)}</span>
              {selected.draft.sourceAppPackage && <span>{t('معرّف التطبيق:', locale)} {selected.draft.sourceAppPackage}</span>}
              {selected.draft.sourceTimestamp && <span>{t('وقت الإشعار:', locale)} {new Date(selected.draft.sourceTimestamp).toLocaleString(locale==='ar'?'ar-EG':'en-EG')}</span>}
              <details><summary>{t('عرض النص الأصلي للمراجعة', locale)}</summary><pre>{selected.draft.rawText}</pre></details>
            </div>
            {selected.draft.warnings.map((warning, index) => <p className="inbox-warning" key={index}><ShieldAlert size={15}/>{translateMessage(warning, locale)}</p>)}
            {selected.status !== 'confirmed' && selected.status !== 'rejected' && selected.status !== 'transferred' && <div className="inbox-actions">
              <button className="primary-btn" type="button" onClick={() => confirm(selected)} disabled={!hasRequiredReviewData(selected) || (selected.reviewedFields ?? []).length < 4}><Check size={16}/> {t('تأكيد العرض بعد المراجعة', locale)}</button>
              <button className="subtle-btn" type="button" onClick={() => reject(selected)}><X size={16}/> {t('رفض', locale)}</button>
              <button className="inbox-delete" type="button" onClick={() => remove(selected)}><Trash2 size={16}/> {t('حذف', locale)}</button>
            </div>}
            {selected.status === 'confirmed' && <div className="inbox-actions"><button className="primary-btn" type="button" onClick={() => transfer(selected)}><ChevronDown size={16}/> {t('نقل العرض المؤكد للحاسبة', locale)}</button>
              <button className="inbox-delete" type="button" onClick={() => remove(selected)}><Trash2 size={16}/> {t('حذف', locale)}</button></div>}
            {selected.status === 'rejected' && <div className="inbox-actions"><button className="inbox-delete" type="button" onClick={() => remove(selected)}><Trash2 size={16}/> {t('حذف نهائي', locale)}</button></div>}
            {selected.status === 'transferred' && <p className="inbox-success" role="status">{t('تم نقل هذا العرض للحاسبة بالفعل. لن يظهر زر النقل مرة أخرى.', locale)}</p>}
          </div>}
      </div>
    </div>
  </section>
}

function emptyField<T>() {
  return { value: null as T | null, confidence: 0, evidence: [], status: 'missing' as const }
}
