import { useCallback, useEffect, useState } from 'react'
import { diagnosisCode, parseUberCardAccessStatus, uberCardAccessState, type UberCaptureDiagnosis, type UberCardAccessState, type UberCardAccessStatus } from './uberCardAccess'
import { t, type TranslationKey } from '../lib/i18n'
import './uber-card-access.css'

interface UberCardBridge {
  getUberCardAccessJson: () => string
  setUberCardConsent: (enabled: boolean) => boolean
  openAccessibilitySettings: () => boolean
}

function bridge(): UberCardBridge | undefined {
  return (window as unknown as { DriverAndroid?: UberCardBridge }).DriverAndroid
}

const STATE_TEXT: Record<UberCardAccessState, TranslationKey> = {
  unknown: 'جاري التحقق من حالة الخدمة…',
  unavailable: 'الخدمة غير متاحة الآن. تأكد أنها مفعّلة ثم ارجع إلى التطبيق.',
  not_enabled: 'الخدمة غير مفعّلة في إعدادات Android.',
  needs_consent: 'الخدمة مفعّلة، لكن لم توافق بعد على قراءة بطاقة العرض.',
  enabled: 'الخدمة مفعّلة وجاهزة لقراءة بطاقات Uber للتحليل.',
  error: 'حدث خطأ أثناء قراءة حالة الخدمة.',
}

const DIAGNOSIS_TEXT: Record<UberCaptureDiagnosis, TranslationKey> = {
  not_enabled: 'التشخيص: الخدمة غير مفعّلة في إعدادات Android.',
  stored_not_listed: 'التشخيص: إعدادات Android تحفظ الخدمة كمفعّلة، لكن النظام لا يشغّلها الآن. أعد تشغيل الهاتف، ثم تأكد أن Xiaomi لا يقيّد التطبيق (Autostart أو تقييد البطارية). لا حاجة لتعديل شيء داخل التطبيق.',
  stale_component: 'التشخيص: إعدادات Android تحفظ نسخة قديمة من الخدمة بعد تحديث التطبيق. أوقف الخدمة من إعدادات Accessibility ثم شغّلها مرة واحدة.',
  not_connected: 'التشخيص: الخدمة مفعّلة لكنها غير متصلة بالتطبيق. أعد فتح التطبيق.',
  not_consented: 'التشخيص: الخدمة مفعّلة لكنك لم توافق على القراءة بعد.',
  no_events: 'التشخيص: لم تصل أي أحداث من Uber Driver. افتح التطبيق واستنَ ظهور طلب.',
  no_window: 'التشخيص: وصل حدث من Uber لكن لا توجد نافذة قابلة للقراءة.',
  empty_tree: 'التشخيص: نافذة Uber بدون نصوص قابلة للقراءة. Uber قد لا يعرض نص البطاقة لخدمات Accessibility.',
  parser_no_offer: 'التشخيص: قُرئت عناصر من الشاشة لكن لم يظهر فيها نص عرض (أجرة أو مسافة أو وقت).',
  fare_not_found: 'التشخيص: قُرئت عناصر البطاقة لكن لم يُعرف مبلغ الأجرة بوضوح، لذلك لم يُحفظ العرض.',
  processor_not_relevant: 'التشخيص: ظهر نص عرض لكن المحرك رفضه لأنه لا يحتوي نمط طلب رحلة واضح.',
  extracted: 'التشخيص: تم استخراج العرض وإضافته لسجل العروض.',
  waiting_for_processor: 'التشخيص: تم إرسال العرض للمعالجة…',
  waiting_for_card: 'التشخيص: في انتظار ظهور بطاقة عرض.',
  processor_other: 'التشخيص: توقفت المعالجة عند المحرك المشترك. راجع رمز النتيجة.',
}

const REASON_TEXT: Record<string, TranslationKey> = {
  not_started: 'لم تُسجَّل أي بطاقة بعد',
  not_consented: 'لم توافق على القراءة',
  no_window: 'لا توجد نافذة Uber نشطة الآن',
  no_offer_text: 'لم يظهر نص عرض واضح على الشاشة',
  no_fare: 'لم يُعرف مبلغ الأجرة بوضوح على البطاقة',
  duplicate_recent: 'عرض مكرر تم تجاهله',
  submitted: 'تمت إضافة العرض للتحليل',
  error: 'حدث خطأ داخلي',
}

/** Read-only settings panel. It never reports success before Android confirms the service. */
export default function UberCardAccessPanel({ locale }: { locale: 'ar' | 'en' }) {
  const native = bridge() !== undefined
  const [status, setStatus] = useState<UberCardAccessStatus | null>(null)
  const [failed, setFailed] = useState(false)

  const refresh = useCallback(() => {
    const api = bridge()
    if (!api) return
    try {
      const parsed = parseUberCardAccessStatus(api.getUberCardAccessJson())
      setStatus(parsed)
      setFailed(parsed === null)
    } catch {
      setStatus(null)
      setFailed(true)
    }
  }, [])

  useEffect(() => {
    if (!native) return
    refresh()
    window.addEventListener('focus', refresh)
    document.addEventListener('visibilitychange', refresh)
    return () => {
      window.removeEventListener('focus', refresh)
      document.removeEventListener('visibilitychange', refresh)
    }
  }, [native, refresh])

  if (!native) return null

  const state = failed ? 'error' : uberCardAccessState(status, native)
  const consented = status?.consented ?? false

  const toggleConsent = () => {
    try {
      bridge()?.setUberCardConsent(!consented)
    } catch {
      setFailed(true)
      return
    }
    refresh()
  }

  const openSettings = () => {
    try {
      if (!bridge()?.openAccessibilitySettings()) setFailed(true)
    } catch {
      setFailed(true)
    }
  }

  return (
    <section className="uber-card-access" aria-labelledby="uber-card-access-title">
      <h3 id="uber-card-access-title">{t('قراءة عروض Uber', locale)}</h3>
      <p className="uber-card-access-explain">
        {t('تقرأ الخدمة بطاقة العرض الظاهرة فقط لتحليل ربحيتها. لا تقبل الرحلات ولا ترفضها ولا تتحكم في تطبيق Uber.', locale)}
      </p>
      <p className={`uber-card-access-state state-${state}`} role="status">{t(STATE_TEXT[state], locale)}</p>
      {status && diagnosisCode(status) && (
        <p className="uber-card-access-reason" data-diagnosis={diagnosisCode(status)}>
          {t(DIAGNOSIS_TEXT[diagnosisCode(status)!], locale)}
        </p>
      )}
      {status && status.eventsFromUber !== undefined && (
        <p className="uber-card-access-reason">
          {t('أحداث Uber المستلمة', locale)}: {status.eventsFromUber}
          {status.lastWindowCount !== undefined && <> · {t('النوافذ', locale)}: {status.lastWindowCount}</>}
          {status.lastNodeCount !== undefined && <> · {t('العناصر', locale)}: {status.lastNodeCount}{status.lastTruncated ? ' (' + t('مقطوعة', locale) + ')' : ''}</>}
          {status.lastLineCount !== undefined && <> · {t('النصوص', locale)}: {status.lastLineCount}</>}
        </p>
      )}
      {status && (
        <p className="uber-card-access-reason">
          {t('آخر نتيجة', locale)}: {t(REASON_TEXT[status.lastReason] ?? 'حدث خطأ داخلي', locale)}
          {status.lastCardAt > 0 && <> · {new Date(status.lastCardAt).toLocaleTimeString(locale === 'ar' ? 'ar-EG' : 'en-US')}</>}
        </p>
      )}
      <div className="uber-card-access-actions">
        <button type="button" onClick={toggleConsent} aria-pressed={consented}>
          {consented ? t('إلغاء موافقة القراءة', locale) : t('أوافق على قراءة بطاقة العروض للتحليل فقط', locale)}
        </button>
        <button type="button" onClick={openSettings}>{t('فتح إعدادات إمكانية الوصول', locale)}</button>
        <button type="button" onClick={refresh}>{t('تحديث الحالة', locale)}</button>
      </div>
      <p className="uber-card-access-help">
        {t('لإيقاف القراءة: الإعدادات ← إمكانية الوصول ← قراءة عروض Uber ← إيقاف، أو ألغِ الموافقة من هنا.', locale)}
      </p>
    </section>
  )
}
