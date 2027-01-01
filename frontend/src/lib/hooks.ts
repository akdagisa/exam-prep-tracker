import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import { toISODate } from './format'

/** Basit veri yükleme hook'u: { data, error, loading, reload }. */
export function useAsync<T>(fn: () => Promise<T>, deps: unknown[] = []) {
  const [data, setData] = useState<T | undefined>(undefined)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)

  // eslint-disable-next-line react-hooks/exhaustive-deps
  const load = useCallback(fn, deps)

  const reload = useCallback(async () => {
    setLoading(true)
    try {
      setData(await load())
      setError(null)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setLoading(false)
    }
  }, [load])

  useEffect(() => {
    void reload()
  }, [reload])

  return { data, error, loading, reload, setData }
}

export type ThemeMode = 'light' | 'soft' | 'dark'
export const THEME_LABEL: Record<ThemeMode, string> = { light: 'Açık', soft: 'Yumuşak', dark: 'Koyu' }
const THEME_EVENT = 'kpss-theme'

function readTheme(): ThemeMode {
  const c = document.documentElement.classList
  return c.contains('dark') ? 'dark' : c.contains('soft') ? 'soft' : 'light'
}

/** Üç modlu tema. Varsayılan "Yumuşak". Seçim tarayıcıda saklanır; tüm bileşenler senkron kalır. */
export function useTheme() {
  const [mode, setModeState] = useState<ThemeMode>(readTheme)

  useEffect(() => {
    const sync = () => setModeState(readTheme())
    window.addEventListener(THEME_EVENT, sync)
    return () => window.removeEventListener(THEME_EVENT, sync)
  }, [])

  const setMode = useCallback((m: ThemeMode) => {
    const c = document.documentElement.classList
    c.remove('dark', 'soft')
    if (m !== 'light') c.add(m)
    try { localStorage.setItem('theme', m) } catch { /* gizli mod */ }
    window.dispatchEvent(new Event(THEME_EVENT))
  }, [])

  const cycle = () => setMode(mode === 'soft' ? 'light' : mode === 'light' ? 'dark' : 'soft')
  return { mode, setMode, cycle }
}

/** Başlangıçtan bu yana geçen süre, her saniye güncellenir: "01:23:45". */
export function useElapsed(startedAt: string | undefined) {
  const [now, setNow] = useState(Date.now())
  useEffect(() => {
    if (!startedAt) return
    const id = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(id)
  }, [startedAt])
  if (!startedAt) return '00:00:00'
  const sec = Math.max(0, Math.floor((now - new Date(startedAt).getTime()) / 1000))
  const p = (n: number) => String(n).padStart(2, '0')
  return `${p(Math.floor(sec / 3600))}:${p(Math.floor((sec % 3600) / 60))}:${p(sec % 60)}`
}

const TIMER_EVENT = 'kpss-timer'
/** Kronometre başka bir yerden başlatıldığında üstteki kronometre çubuğunu hemen yeniler. */
export const notifyTimerChanged = () => window.dispatchEvent(new Event(TIMER_EVENT))
export function useTimerChanged(fn: () => void) {
  useEffect(() => {
    const onVisible = () => { if (document.visibilityState === 'visible') fn() }
    window.addEventListener(TIMER_EVENT, fn)
    document.addEventListener('visibilitychange', onVisible)
    return () => {
      window.removeEventListener(TIMER_EVENT, fn)
      document.removeEventListener('visibilitychange', onVisible)
    }
  }, [fn])
}

const PLAN_EVENT = 'kpss-plan'
/**
 * Plan her gün, uygulama ilk açıldığında bir kez yenilenir (günde bir kez kuralını sunucu uygular).
 * Sekme gece boyunca açık kaldıysa ertesi gün sekmeye dönünce de denenir.
 */
export function useDailyPlanRefresh() {
  useEffect(() => {
    let doneOn = ''
    const run = () => {
      const today = toISODate(new Date())
      if (document.visibilityState !== 'visible' || doneOn === today) return
      doneOn = today
      api.refreshPlan().then((r) => { if (r.changed) window.dispatchEvent(new Event(PLAN_EVENT)) })
        .catch(() => { doneOn = '' }) // bağlantı yoksa sekmeye dönünce yeniden denenir
    }
    run()
    document.addEventListener('visibilitychange', run)
    return () => document.removeEventListener('visibilitychange', run)
  }, [])
}
export function usePlanChanged(fn: () => void) {
  useEffect(() => {
    window.addEventListener(PLAN_EVENT, fn)
    return () => window.removeEventListener(PLAN_EVENT, fn)
  }, [fn])
}
