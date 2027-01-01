import { useCallback, useEffect, useMemo, useState } from 'react'
import { Map as MapIcon, Pause, Pencil, Play, RefreshCw, Undo2 } from 'lucide-react'
import { api } from '../api/client'
import type { ConfirmTopic, Plan, PlanForecast, PlanSettings, Topic } from '../api/types'
import { addDays, formatDate, formatMinutes, parseISODate, startOfWeek, toISODate } from '../lib/format'
import { useAsync, usePlanChanged } from '../lib/hooks'
import { Badge, Button, Card, ErrorBanner, Field, Modal, ProgressBar } from './ui'
import { SubjectDot } from './StatusBadges'

const DAYS = ['Pzt', 'Sal', 'Çar', 'Per', 'Cum', 'Cmt', 'Paz']
const LONG = { day: 'numeric', month: 'long', year: 'numeric' } as const

/** Çalışma Planı sayfasının üstündeki yol haritası: planı kurar, gidişatı ve sonraki haftaları gösterir. */
export function RoadmapCard({ topics, onChanged }: { topics: Topic[]; onChanged: () => Promise<unknown> }) {
  const { data: plan, error, loading, reload } = useAsync(api.plan)
  const [editing, setEditing] = useState(false)

  const changed = useCallback(async () => { await Promise.all([reload(), onChanged()]) }, [reload, onChanged])
  usePlanChanged(changed)
  if (loading && !plan) return null

  return (
    <div className="mb-4">
      <ErrorBanner message={error} />
      {!plan ? (
        <Card>
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="min-w-0 flex-1 basis-64">
              <h2 className="flex items-center gap-1.5 text-sm font-semibold"><MapIcon size={15} /> Yol haritanı kur</h2>
              <p className="mt-1 text-sm text-slate-500">Hangi gün ne kadar çalışabildiğini yaz; uygulama konularını bitirmek istediğin tarihe kadar günlere dağıtsın. Kendi eklediğin görevlere dokunmaz.</p>
            </div>
            <Button onClick={() => setEditing(true)} disabled={topics.length === 0}>Planı kur</Button>
          </div>
          {topics.length === 0 && <p className="mt-2 text-xs text-slate-500">Önce Dersler &amp; Konular sayfasından konularını ekle.</p>}
        </Card>
      ) : <Roadmap plan={plan} topics={topics} onEdit={() => setEditing(true)} onChanged={changed} />}
      <PlanModal open={editing} plan={plan} topics={topics} onClose={() => setEditing(false)}
        onSaved={async () => { setEditing(false); await changed() }} />
    </div>
  )
}

function Roadmap({ plan, topics, onEdit, onChanged }: { plan: Plan; topics: Topic[]; onEdit: () => void; onChanged: () => Promise<void> }) {
  const waiting = plan.settings.startDate > toISODate(new Date())
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [upToDate, setUpToDate] = useState(false)

  async function act(fn: () => Promise<unknown>) {
    setBusy(true)
    setUpToDate(false)
    try {
      await fn()
      setError(null)
      await onChanged()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card>
      <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
        <h2 className="inline-flex items-center gap-1.5 text-sm font-semibold text-slate-700 dark:text-slate-200"><MapIcon size={14} /> Yol haritası</h2>
        <div className="flex flex-wrap gap-2">
          {!plan.pausedOn && <Button variant="secondary" size="sm" disabled={busy} onClick={() => act(async () => { const r = await api.refreshPlan(true); setUpToDate(!r.changed) })}><RefreshCw size={13} /> Şimdi yenile</Button>}
          {!plan.pausedOn && <Button variant="secondary" size="sm" disabled={busy} onClick={() => act(api.pausePlan)}><Pause size={13} /> Duraklat</Button>}
          <Button variant="secondary" size="sm" onClick={onEdit}><Pencil size={13} /> Planı düzenle</Button>
        </div>
      </div>
      <ErrorBanner message={error} />
      {upToDate && <p role="status" className="mb-3 text-sm text-slate-500">Plan güncel, değişen bir şey yok.</p>}
      {plan.pausedOn && (
        <div className="mb-4 flex flex-wrap items-center justify-between gap-2 rounded-lg border border-amber-300 bg-amber-50/60 p-3 text-sm dark:border-amber-800 dark:bg-amber-950/30">
          <span>Plan {formatDate(plan.pausedOn, LONG)} gününden beri duraklatıldı. Devam ettiğinde kalan konular o günden itibaren dağıtılır.</span>
          <Button size="sm" disabled={busy} onClick={() => act(api.resumePlan)}><Play size={13} /> Devam et</Button>
        </div>
      )}
      {plan.change && (
        <div className="mb-4 rounded-lg border border-blue-200 bg-blue-50/60 p-3 text-sm dark:border-blue-900 dark:bg-blue-950/30">
          <div className="flex items-center justify-between gap-2">
            <span className="font-medium">Plan yenilendi · {formatDate(plan.change.date)}</span>
            {plan.change.canUndo && <Button size="sm" variant="secondary" disabled={busy} title="Yarın plan yeniden hesaplanır" onClick={() => act(api.undoPlan)}><Undo2 size={13} /> Geri al</Button>}
          </div>
          <ul className="mt-1.5 list-disc pl-5 text-slate-600 dark:text-slate-300">{plan.change.lines.map((l) => <li key={l}>{l}</li>)}</ul>
        </div>
      )}
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        <div>
          <div className="text-xs text-slate-500">Biten konu</div>
          <div className="mt-0.5 text-lg font-semibold tabular-nums">{plan.finishedTopics} / {plan.totalTopics}</div>
          <div className="mt-1.5"><ProgressBar value={plan.totalTopics ? (plan.finishedTopics / plan.totalTopics) * 100 : 0} tone="green" /></div>
        </div>
        <div>
          <div className="text-xs text-slate-500">Plan aksamazsa biter</div>
          <div className="mt-0.5 text-lg font-semibold">{plan.forecast.finish ? formatDate(plan.forecast.finish, LONG) : 'Hesaplanamıyor'}</div>
          {waiting && <div className="mt-1 text-xs text-slate-500">Plan {formatDate(plan.settings.startDate, LONG)} günü başlıyor.</div>}
        </div>
        <div>
          <div className="text-xs text-slate-500">Hedefin</div>
          <div className="mt-0.5 text-lg font-semibold">{formatDate(plan.settings.targetDate, LONG)}</div>
        </div>
      </div>
      <ForecastNote forecast={plan.forecast} target={plan.settings.targetDate} className="mt-4" />
      {plan.tempo && (
        <p className="mt-3 text-sm text-slate-600 dark:text-slate-300">
          <span className="mr-2"><Badge tone={plan.tempo.onTime ? 'green' : 'amber'}>Tempon %{plan.tempo.percent}</Badge></span>
          Son haftalarda planladığın {formatMinutes(plan.tempo.plannedMinutes)} sürenin {formatMinutes(plan.tempo.actualMinutes)} kadarını çalıştın.{' '}
          {plan.tempo.finish ? <>Böyle giderse konular <b>{formatDate(plan.tempo.finish, LONG)}</b> günü biter{plan.tempo.onTime ? '.' : '; hedefinden sonra.'}</>
            : 'Bu tempoyla bitiş tarihi hesaplanamıyor. Günlük süreyi gerçekten ayırabildiğin kadara indirmeyi dene.'}
        </p>
      )}

      {plan.toConfirm.length > 0 && (
        <div className="mt-4 rounded-lg border border-slate-200 p-3 dark:border-slate-700">
          <div className="text-sm font-medium">Bu konuların süresi doldu, bitti mi?</div>
          <ul className="mt-2 flex flex-col gap-2">
            {plan.toConfirm.map((t) => <ConfirmRow key={t.id} t={t} topic={topics.find((x) => x.id === t.id)} onChanged={onChanged} />)}
          </ul>
        </div>
      )}

      {!plan.pausedOn && plan.nextWeeks.length > 0 && (
        <details className="mt-4">
          <summary className="cursor-pointer text-sm font-medium">Sonraki haftalar (tahmin)</summary>
          <ul className="mt-1 divide-y divide-slate-100 dark:divide-slate-800">
            {plan.nextWeeks.map((w) => (
              <li key={w.start} className="flex flex-col gap-1 py-2 text-sm sm:flex-row sm:items-baseline sm:gap-4">
                <span className="w-36 shrink-0 text-xs tabular-nums text-slate-500">{formatDate(w.start)} – {formatDate(toISODate(addDays(parseISODate(w.start), 6)))}</span>
                <span className="flex min-w-0 flex-1 flex-wrap gap-x-3 gap-y-1">
                  {w.topics.map((t) => (
                    <span key={t.id} className="inline-flex min-w-0 items-center gap-1.5"><SubjectDot color={t.subjectColor} /><span>{t.name}</span></span>
                  ))}
                  {w.topics.length === 0 && <span className="text-slate-500">Yalnızca tekrar</span>}
                </span>
                <span className="shrink-0 text-xs text-slate-500">{formatMinutes(w.minutes)}{w.reviews > 0 ? ` · ${w.reviews} tekrar` : ''}</span>
              </li>
            ))}
          </ul>
        </details>
      )}
    </Card>
  )
}

function ForecastNote({ forecast: f, target, className = '' }: { forecast: PlanForecast; target: string; className?: string }) {
  if (f.onTime && f.finish) {
    const weeks = Math.floor((parseISODate(target).getTime() - parseISODate(f.finish).getTime()) / (7 * 86_400_000))
    return (
      <div className={className}>
        <Badge tone="green">Yetişiyor</Badge>
        <span className="ml-2 text-sm text-slate-600 dark:text-slate-300">{weeks > 0 ? `Aksayan günler için ${weeks} hafta payın var.` : 'Payın çok az; kaçan her gün bitişi geciktirir.'}</span>
      </div>
    )
  }
  return (
    <div className={className}>
      <Badge tone="amber">Hedefe yetişmiyor</Badge>
      <p className="mt-1.5 text-sm text-slate-600 dark:text-slate-300">
        Üç yolun var: {f.requiredWeeklyMinutes ? <>haftalık süreyi {formatMinutes(f.weeklyMinutes)} yerine yaklaşık <b>{formatMinutes(f.requiredWeeklyMinutes)}</b> yap, </> : 'haftalık süreyi artır, '}
        bitiş tarihini ileri al ya da bazı konuları plan dışı bırak.
      </p>
    </div>
  )
}

function ConfirmRow({ t, topic, onChanged }: { t: ConfirmTopic; topic: Topic | undefined; onChanged: () => Promise<void> }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  async function save(patch: Partial<Topic>) {
    if (!topic) return
    setBusy(true)
    try {
      await api.updateTopic(topic.id, {
        name: topic.name, status: topic.status, priority: topic.priority, estimatedMinutes: topic.estimatedMinutes, learningLevel: topic.learningLevel,
        lastReviewedOn: topic.lastReviewedOn, nextReviewOn: topic.nextReviewOn, notes: topic.notes, ...patch,
      })
      await onChanged()
    } catch (e) {
      setError((e as Error).message)
      setBusy(false)
    }
  }
  return (
    <li className="flex flex-wrap items-center justify-between gap-2 text-sm">
      <span className="inline-flex min-w-0 items-center gap-1.5"><SubjectDot color={t.subjectColor} /> {t.name}
        <span className="text-xs text-slate-500">{formatMinutes(t.studiedMinutes)} çalıştın</span></span>
      <span className="flex gap-2">
        <Button size="sm" disabled={busy || !topic} onClick={() => save({ status: 'COMPLETED', nextReviewOn: null })}>Bitti</Button>
        <Button size="sm" variant="secondary" disabled={busy || !topic} onClick={() => save({ estimatedMinutes: t.studiedMinutes + 60 })}>1 saat daha</Button>
      </span>
      {error && <span className="basis-full text-xs text-red-600">{error}</span>}
    </li>
  )
}

interface Form { startDate: string; targetDate: string; days: string[]; high: string; medium: string; low: string; review: string; excluded: number[] }

const toSettings = (f: Form): PlanSettings => ({
  startDate: f.startDate, targetDate: f.targetDate, dayMinutes: f.days.map((d) => Number(d) || 0),
  highMinutes: Math.round(Number(f.high) * 60), mediumMinutes: Math.round(Number(f.medium) * 60), lowMinutes: Math.round(Number(f.low) * 60),
  reviewMinutes: Number(f.review), excludedTopicIds: f.excluded,
})

function PlanModal({ open, plan, topics, onClose, onSaved }: {
  open: boolean; plan: Plan | undefined; topics: Topic[]; onClose: () => void; onSaved: () => Promise<void>
}) {
  const [f, setF] = useState<Form | null>(null)
  const [forecast, setForecast] = useState<PlanForecast | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [removing, setRemoving] = useState(false)

  useEffect(() => {
    if (!open) return
    setError(null)
    setForecast(null)
    setRemoving(false)
    if (plan) {
      const s = plan.settings
      setF({
        startDate: s.startDate, targetDate: s.targetDate, days: s.dayMinutes.map(String), high: String(s.highMinutes / 60),
        medium: String(s.mediumMinutes / 60), low: String(s.lowMinutes / 60), review: String(s.reviewMinutes), excluded: s.excludedTopicIds,
      })
      return
    }
    setF(null)
    // Öneri: haftalık hedef dört güne bölünür; plan, elle girilmiş görevlerin bittiği haftadan sonra başlar.
    const now = new Date()
    Promise.all([api.settings(), api.tasks(toISODate(now), toISODate(addDays(now, 90)))]).then(([s, tasks]) => {
      const day = String(Math.max(15, Math.round(s.weeklyGoalMinutes / 4 / 5) * 5))
      const last = tasks.filter((t) => t.status === 'PLANNED').map((t) => t.taskDate).sort().pop()
      setF({
        startDate: last ? toISODate(addDays(startOfWeek(parseISODate(last)), 7)) : toISODate(now), targetDate: '',
        days: [day, '0', day, '0', day, day, '0'], high: '4', medium: '2.5', low: '1.5', review: '30', excluded: [],
      })
    }).catch((e) => setError((e as Error).message))
  }, [open, plan])

  // Yazdıkça hesap: son değişiklikten 400 ms sonra sunucuya sorulur, hiçbir şey kaydedilmez.
  useEffect(() => {
    if (!open || !f?.targetDate || !f.startDate) return
    let current = true
    const id = setTimeout(() => {
      api.previewPlan(toSettings(f)).then((r) => { if (current) { setForecast(r); setError(null) } })
        .catch((e) => { if (current) { setForecast(null); setError((e as Error).message) } })
    }, 400)
    return () => { current = false; clearTimeout(id) }
  }, [open, f])

  const weekly = (f?.days ?? []).reduce((a, d) => a + (Number(d) || 0), 0)
  const bySubject = useMemo(() => {
    const m = new Map<string, Topic[]>()
    topics.filter((t) => t.status === 'NOT_STARTED' || t.status === 'IN_PROGRESS' || f?.excluded.includes(t.id))
      .forEach((t) => m.set(t.subjectName, [...(m.get(t.subjectName) ?? []), t]))
    return [...m.entries()]
  }, [topics, f?.excluded])

  async function run(fn: () => Promise<unknown>) {
    setBusy(true)
    try {
      await fn()
      await onSaved()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Modal open={open} title={plan ? 'Planı düzenle' : 'Yol haritanı kur'} onClose={onClose} wide>
      <ErrorBanner message={error} />
      {f && (
        <form className="mt-3 flex flex-col gap-4" onSubmit={(e) => { e.preventDefault(); void run(() => api.savePlan(toSettings(f))) }}>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <Field label="Plan başlangıcı"><input type="date" value={f.startDate} onChange={(e) => setF({ ...f, startDate: e.target.value })} required /></Field>
            <Field label="Konular şu tarihe kadar bitsin" hint="Kendi hedefin. Sınavdan önce deneme ve tekrar için zaman bırak.">
              <input type="date" value={f.targetDate} min={f.startDate} onChange={(e) => setF({ ...f, targetDate: e.target.value })} required />
            </Field>
          </div>
          <div>
            <div className="text-sm font-medium text-slate-700 dark:text-slate-300">Günlük süre (dakika)</div>
            <div className="mt-1 grid grid-cols-4 gap-2 sm:grid-cols-7">
              {DAYS.map((d, i) => (
                <label key={d} className="flex flex-col gap-1 text-xs text-slate-500">{d}
                  <input type="number" min={0} max={900} step={5} aria-label={`${d} dakika`} value={f.days[i]}
                    onChange={(e) => setF({ ...f, days: f.days.map((x, j) => (j === i ? e.target.value : x)) })} />
                </label>
              ))}
            </div>
            <div className="mt-1 text-xs text-slate-500">Haftada toplam {formatMinutes(weekly)}. Çalışmayacağın güne 0 yaz.</div>
          </div>

          <details className="rounded-lg border border-slate-200 p-3 dark:border-slate-700">
            <summary className="cursor-pointer text-sm font-medium">Konu süreleri</summary>
            <p className="mt-2 text-xs text-slate-500">Süresini kendin yazmadığın konular için kullanılır. Bunlar tahmindir, istediğin gibi değiştir.</p>
            <div className="mt-2 grid grid-cols-2 gap-3 sm:grid-cols-4">
              <Field label="Yüksek (saat)"><input type="number" min={0.5} max={100} step={0.5} value={f.high} onChange={(e) => setF({ ...f, high: e.target.value })} required /></Field>
              <Field label="Orta (saat)"><input type="number" min={0.5} max={100} step={0.5} value={f.medium} onChange={(e) => setF({ ...f, medium: e.target.value })} required /></Field>
              <Field label="Düşük (saat)"><input type="number" min={0.5} max={100} step={0.5} value={f.low} onChange={(e) => setF({ ...f, low: e.target.value })} required /></Field>
              <Field label="Bir tekrar (dk)"><input type="number" min={15} max={120} step={5} value={f.review} onChange={(e) => setF({ ...f, review: e.target.value })} required /></Field>
            </div>
          </details>

          <details className="rounded-lg border border-slate-200 p-3 dark:border-slate-700">
            <summary className="cursor-pointer text-sm font-medium">Plandaki konular{f.excluded.length > 0 ? ` · ${f.excluded.length} konu plan dışı` : ''}</summary>
            <p className="mt-2 text-xs text-slate-500">İşaretini kaldırdığın konu silinmez, yalnızca plana girmez.</p>
            <div className="mt-2 flex max-h-64 flex-col gap-3 overflow-y-auto">
              {bySubject.map(([name, list]) => (
                <fieldset key={name}>
                  <legend className="text-xs font-semibold text-slate-500">{name}</legend>
                  {list.map((t) => (
                    <label key={t.id} className="flex items-center gap-2 py-1 text-sm">
                      <input type="checkbox" checked={!f.excluded.includes(t.id)}
                        onChange={(e) => setF({ ...f, excluded: e.target.checked ? f.excluded.filter((x) => x !== t.id) : [...f.excluded, t.id] })} /> {t.name}
                    </label>
                  ))}
                </fieldset>
              ))}
            </div>
          </details>

          {forecast ? (
            <div className="rounded-lg bg-slate-50 p-3 dark:bg-slate-800/60" role="status">
              <div className="mb-2 text-sm">{forecast.finish ? <>Hiç aksamazsa konular <b>{formatDate(forecast.finish, LONG)}</b> günü biter.</> : 'Bu süreyle konular 5 yıl içinde bitmiyor.'}</div>
              <ForecastNote forecast={forecast} target={f.targetDate} />
            </div>
          ) : !f.targetDate && <p className="text-sm text-slate-500">Bitiş tarihini yazınca planın yetişip yetişmediğini burada göreceksin.</p>}

          {removing ? (
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-red-200 p-3 text-sm dark:border-red-900">
              <span>Plan ve planın eklediği yapılmamış görevler silinir. Çalışma kayıtların kalır.</span>
              <span className="flex gap-2">
                <Button type="button" size="sm" variant="secondary" onClick={() => setRemoving(false)}>Vazgeç</Button>
                <Button type="button" size="sm" variant="danger" disabled={busy} onClick={() => run(api.deletePlan)}>Planı kaldır</Button>
              </span>
            </div>
          ) : (
            <div className="flex flex-wrap justify-end gap-2">
              {plan && <Button type="button" variant="ghost" className="mr-auto" onClick={() => setRemoving(true)}>Planı kaldır</Button>}
              <Button type="button" variant="secondary" onClick={onClose}>Vazgeç</Button>
              <Button type="submit" disabled={busy || !forecast}>{busy ? 'Hesaplanıyor…' : plan ? 'Kaydet ve yeniden hesapla' : 'Planı kur'}</Button>
            </div>
          )}
        </form>
      )}
    </Modal>
  )
}
