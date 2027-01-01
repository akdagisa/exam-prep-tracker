import { useCallback, useEffect, useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { ArrowRight, Check, ChevronLeft, ChevronRight, Pencil, Play, Plus, SkipForward, Trash2, Undo2 } from 'lucide-react'
import { api } from '../api/client'
import type { StudyType, Task, TaskInput, Weekday } from '../api/types'
import { useAsync } from '../lib/hooks'
import { addDays, formatDate, formatMinutes, newRequestId, parseISODate, startOfWeek, STUDY_TYPE_LABEL, toISODate } from '../lib/format'
import { Button, Card, cx, ErrorBanner, Field, Loading, Modal, numOrNull, PageHeader } from '../components/ui'
import { SubjectDot, TaskStatusBadge } from '../components/StatusBadges'
import { RoadmapCard } from '../components/RoadmapCard'
import { SubjectTopicSelect } from '../components/SubjectTopicSelect'

const WEEKDAYS: { key: Weekday; label: string }[] = [
  { key: 'MONDAY', label: 'Pzt' }, { key: 'TUESDAY', label: 'Sal' }, { key: 'WEDNESDAY', label: 'Çar' }, { key: 'THURSDAY', label: 'Per' },
  { key: 'FRIDAY', label: 'Cum' }, { key: 'SATURDAY', label: 'Cmt' }, { key: 'SUNDAY', label: 'Paz' },
]

export default function PlannerPage() {
  const [weekStart, setWeekStart] = useState(() => startOfWeek(new Date()))
  const from = toISODate(weekStart)
  const to = toISODate(addDays(weekStart, 6))
  const tasks = useAsync(() => api.tasks(from, to), [from, to])
  const subjects = useAsync(api.subjects)
  const topics = useAsync(() => api.topics())
  const [modal, setModal] = useState<{ open: boolean; date?: string; edit?: Task }>({ open: false })
  const [deleting, setDeleting] = useState<Task | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const navigate = useNavigate()
  const { reload: reloadTasks } = tasks, { reload: reloadTopics } = topics
  const reloadAll = useCallback(() => Promise.all([reloadTasks(), reloadTopics()]), [reloadTasks, reloadTopics])
  const today = toISODate(new Date())

  const days = useMemo(() => Array.from({ length: 7 }, (_, i) => toISODate(addDays(weekStart, i))), [weekStart])
  const byDay = (d: string) => (tasks.data ?? []).filter((t) => t.taskDate === d)
  const active = (tasks.data ?? []).filter((t) => t.status !== 'CARRIED_OVER')
  const plannedTotal = active.reduce((a, t) => a + t.plannedMinutes, 0)
  const actualTotal = active.reduce((a, t) => a + t.actualMinutes, 0)

  async function act(fn: () => Promise<unknown>) {
    try {
      await fn()
      setError(null)
      await tasks.reload()
    } catch (e) {
      setError((e as Error).message)
    }
  }

  async function startTimer(t: Task) {
    try {
      await api.startTimer({ clientRequestId: newRequestId(), subjectId: t.subjectId, topicId: t.topicId, taskId: t.id, studyType: t.studyType })
      navigate('/sessions')
    } catch (e) {
      setError((e as Error).message)
    }
  }

  return (
    <>
      <PageHeader title="Çalışma Planı"
        subtitle={`${formatDate(from, { day: 'numeric', month: 'long' })} – ${formatDate(to, { day: 'numeric', month: 'long', year: 'numeric' })} · Planlanan ${formatMinutes(plannedTotal)} · Gerçekleşen ${formatMinutes(actualTotal)}`}
        actions={<>
          <Button variant="secondary" onClick={() => setWeekStart(addDays(weekStart, -7))} aria-label="Önceki hafta"><ChevronLeft size={16} /></Button>
          <Button variant="secondary" onClick={() => setWeekStart(startOfWeek(new Date()))}>Bu hafta</Button>
          <Button variant="secondary" onClick={() => setWeekStart(addDays(weekStart, 7))} aria-label="Sonraki hafta"><ChevronRight size={16} /></Button>
          <Button onClick={() => setModal({ open: true, date: today >= from && today <= to ? today : from })}><Plus size={16} /> Görev ekle</Button>
        </>} />
      <ErrorBanner message={error ?? tasks.error} />
      {notice && <div role="status" className="mb-4 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-emerald-800 dark:border-emerald-900 dark:bg-emerald-950 dark:text-emerald-200">{notice}</div>}

      {topics.data && <RoadmapCard topics={topics.data} onChanged={reloadAll} />}

      {tasks.loading && !tasks.data ? <Loading /> : (
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4 2xl:grid-cols-7">
          {days.map((d) => {
            const list = byDay(d)
            const planned = list.filter((t) => t.status !== 'CARRIED_OVER').reduce((a, t) => a + t.plannedMinutes, 0)
            const actual = list.filter((t) => t.status !== 'CARRIED_OVER').reduce((a, t) => a + t.actualMinutes, 0)
            return (
              <Card key={d} className={cx('p-3! lg:min-h-[220px]', d === today && 'ring-2 ring-blue-500/40')}>
                <div className="mb-2 flex items-center justify-between">
                  <div>
                    <div className="text-sm font-semibold capitalize">{parseISODate(d).toLocaleDateString('tr-TR', { weekday: 'long' })}</div>
                    <div className="text-xs text-slate-500">{formatDate(d)} · {formatMinutes(actual)} / {formatMinutes(planned)}</div>
                  </div>
                  <button onClick={() => setModal({ open: true, date: d })} className="rounded p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-700 dark:hover:bg-slate-800" aria-label="Bu güne görev ekle">
                    <Plus size={16} />
                  </button>
                </div>
                <ul className="flex flex-col gap-2">
                  {list.map((t) => (
                    <TaskItem key={t.id} t={t} isPast={d < today}
                      onDone={() => act(() => api.setTaskStatus(t.id, 'DONE'))}
                      onSkip={() => act(() => api.setTaskStatus(t.id, 'SKIPPED'))}
                      onUndo={() => act(() => api.setTaskStatus(t.id, 'PLANNED'))}
                      onCarry={() => act(() => api.carryOver(t.id, toISODate(addDays(parseISODate(t.taskDate < today ? today : t.taskDate), t.taskDate < today ? 0 : 1))))}
                      onEdit={() => setModal({ open: true, edit: t })}
                      onDelete={() => { if (t.status === 'PLANNED') setDeleting(t); else if (confirm('Görev silinsin mi?')) void act(() => api.deleteTask(t.id)) }}
                      onStart={() => startTimer(t)} />
                  ))}
                </ul>
              </Card>
            )
          })}
        </div>
      )}

      <TaskModal state={modal} subjects={subjects.data ?? []} topics={topics.data ?? []}
        onClose={() => setModal({ open: false })}
        onSaved={async (message) => { setModal({ open: false }); setNotice(message ?? null); await tasks.reload() }} />

      <Modal open={!!deleting} title="Görevi sil" onClose={() => setDeleting(null)}>
        <p className="text-sm text-slate-600 dark:text-slate-300">
          Haftalık tekrarlanan bir görevse, sonraki haftaların aynı gününde duran aynı görevleri de silebilirsin. Tamamladığın görevlere dokunulmaz.
        </p>
        <div className="mt-4 flex flex-wrap justify-end gap-2">
          <Button variant="secondary" onClick={() => setDeleting(null)}>Vazgeç</Button>
          <Button variant="secondary" onClick={() => { const t = deleting!; setDeleting(null); void act(async () => { const r = await api.deleteFollowingTasks(t.id); setNotice(`${r.deleted} görev silindi.`) }) }}>Bunu ve sonraki haftaları</Button>
          <Button variant="danger" onClick={() => { const t = deleting!; setDeleting(null); setNotice(null); void act(() => api.deleteTask(t.id)) }}>Yalnızca bunu sil</Button>
        </div>
      </Modal>
    </>
  )
}

function TaskItem({ t, isPast, onDone, onSkip, onUndo, onCarry, onEdit, onDelete, onStart }: {
  t: Task; isPast: boolean; onDone: () => void; onSkip: () => void; onUndo: () => void; onCarry: () => void
  onEdit: () => void; onDelete: () => void; onStart: () => void
}) {
  const open = t.status === 'PLANNED' || t.status === 'SKIPPED'
  return (
    <li className={cx('rounded-lg border p-2.5 text-xs dark:border-slate-700',
      t.status === 'CARRIED_OVER' || t.status === 'SKIPPED' ? 'border-dashed opacity-60' : 'border-slate-200',
      isPast && t.status === 'PLANNED' && 'border-amber-300 bg-amber-50/50 dark:border-amber-700 dark:bg-amber-950/20')}>
      <div className="flex items-start justify-between gap-1">
        <div className="flex min-w-0 items-center gap-1.5 font-medium text-slate-800 dark:text-slate-100">
          <SubjectDot color={t.subjectColor} />
          <span className="truncate">{t.subjectName ?? 'Genel'}</span>
        </div>
        <TaskStatusBadge s={t.status} />
      </div>
      {t.topicName && <div className="mt-1 truncate text-slate-600 dark:text-slate-300">{t.topicName}</div>}
      <div className="mt-1 text-slate-500">
        {t.startTime ? `${t.startTime.slice(0, 5)}${t.endTime ? '–' + t.endTime.slice(0, 5) : ''} · ` : ''}{STUDY_TYPE_LABEL[t.studyType]}{t.autoPlanned ? ' · Plan' : ''}
      </div>
      <div className="mt-1 tabular-nums text-slate-500">{formatMinutes(t.actualMinutes)} / {formatMinutes(t.plannedMinutes)}</div>
      {t.status !== 'CARRIED_OVER' && (
        <div className="mt-2 flex flex-wrap gap-0.5">
          {t.status === 'PLANNED' && <IconBtn label="Kronometre başlat" onClick={onStart}><Play size={13} /></IconBtn>}
          {open && <IconBtn label="Tamamlandı" onClick={onDone}><Check size={13} /></IconBtn>}
          {t.status === 'PLANNED' && <IconBtn label="Atla" onClick={onSkip}><SkipForward size={13} /></IconBtn>}
          {!open && <IconBtn label="Geri al" onClick={onUndo}><Undo2 size={13} /></IconBtn>}
          {open && <IconBtn label={isPast ? 'Bugüne taşı' : 'Yarına taşı'} onClick={onCarry}><ArrowRight size={13} /></IconBtn>}
          {open && <IconBtn label="Düzenle" onClick={onEdit}><Pencil size={13} /></IconBtn>}
          <IconBtn label="Sil" onClick={onDelete}><Trash2 size={13} /></IconBtn>
        </div>
      )}
    </li>
  )
}

function IconBtn({ label, onClick, children }: { label: string; onClick: () => void; children: React.ReactNode }) {
  return (
    <button onClick={onClick} title={label} aria-label={label}
      className="rounded p-1.5 text-slate-500 hover:bg-slate-100 hover:text-slate-900 dark:hover:bg-slate-800 dark:hover:text-slate-100">
      {children}
    </button>
  )
}

function TaskModal({ state, subjects, topics, onClose, onSaved }: {
  state: { open: boolean; date?: string; edit?: Task }
  subjects: Parameters<typeof SubjectTopicSelect>[0]['subjects']
  topics: Parameters<typeof SubjectTopicSelect>[0]['topics']
  onClose: () => void; onSaved: (message?: string) => void
}) {
  const [repeat, setRepeat] = useState({ on: false, days: [] as Weekday[], until: '' })
  const [f, setF] = useState({ subjectId: null as number | null, topicId: null as number | null, taskDate: '', startTime: '', endTime: '', planned: '', studyType: 'LEARNING' as StudyType, notes: '' })
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!state.open) return
    const t = state.edit
    setF(t ? {
      subjectId: t.subjectId, topicId: t.topicId, taskDate: t.taskDate, startTime: t.startTime?.slice(0, 5) ?? '', endTime: t.endTime?.slice(0, 5) ?? '',
      planned: String(t.plannedMinutes), studyType: t.studyType, notes: t.notes ?? '',
    } : { subjectId: null, topicId: null, taskDate: state.date ?? toISODate(new Date()), startTime: '', endTime: '', planned: '60', studyType: 'LEARNING', notes: '' })
    const first = parseISODate(state.date ?? toISODate(new Date()))
    setRepeat({ on: false, days: [WEEKDAYS[(first.getDay() + 6) % 7].key], until: toISODate(addDays(first, 28)) })
    setError(null)
  }, [state])

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    const input: TaskInput = {
      subjectId: f.subjectId, topicId: f.topicId, taskDate: f.taskDate,
      startTime: f.startTime || null, endTime: f.endTime || null,
      // Başlangıç+bitiş girildiyse ve süre boşsa backend süreyi saatlerden hesaplar.
      plannedMinutes: numOrNull(f.planned), studyType: f.studyType, notes: f.notes || null,
    }
    try {
      if (state.edit) await api.updateTask(state.edit.id, input)
      else if (repeat.on) {
        const r = await api.createRecurringTask(input, repeat.days, repeat.until)
        return onSaved(`${r.created} görev eklendi.${r.skipped ? ` ${r.skipped} günde aynı görev zaten vardı, tekrar eklenmedi.` : ''}`)
      } else await api.createTask(input)
      onSaved()
    } catch (err) {
      setError((err as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Modal open={state.open} title={state.edit ? 'Görevi düzenle' : 'Yeni görev'} onClose={onClose}>
      <form onSubmit={submit} className="grid grid-cols-2 gap-4">
        <div className="col-span-2"><ErrorBanner message={error} /></div>
        <SubjectTopicSelect subjects={subjects} topics={topics} subjectId={f.subjectId} topicId={f.topicId}
          onChange={(subjectId, topicId) => setF({ ...f, subjectId, topicId })} />
        <Field label="Gün"><input type="date" value={f.taskDate} onChange={(e) => setF({ ...f, taskDate: e.target.value })} required /></Field>
        <Field label="Çalışma türü">
          <select value={f.studyType} onChange={(e) => setF({ ...f, studyType: e.target.value as StudyType })}>
            {Object.entries(STUDY_TYPE_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select>
        </Field>
        <Field label="Başlangıç saati"><input type="time" value={f.startTime} onChange={(e) => setF({ ...f, startTime: e.target.value, planned: e.target.value && f.endTime ? '' : f.planned })} /></Field>
        <Field label="Bitiş saati"><input type="time" value={f.endTime} onChange={(e) => setF({ ...f, endTime: e.target.value, planned: f.startTime && e.target.value ? '' : f.planned })} /></Field>
        <Field label="Planlanan süre (dk)" hint="Saatler girildiyse boş bırakabilirsin." className="col-span-2">
          <input type="number" min={1} max={1440} value={f.planned} onChange={(e) => setF({ ...f, planned: e.target.value })} />
        </Field>
        <Field label="Not" className="col-span-2"><textarea rows={2} value={f.notes} onChange={(e) => setF({ ...f, notes: e.target.value })} /></Field>
        {!state.edit && (
          <div className="col-span-2 flex flex-col gap-3 rounded-lg border border-slate-200 p-3 dark:border-slate-700">
            <label className="flex items-center gap-2 text-sm font-medium">
              <input type="checkbox" checked={repeat.on} onChange={(e) => setRepeat({ ...repeat, on: e.target.checked })} /> Her hafta tekrarla
            </label>
            {repeat.on && (
              <>
                <div className="flex flex-wrap gap-1.5" role="group" aria-label="Tekrar günleri">
                  {WEEKDAYS.map(({ key, label }) => {
                    const on = repeat.days.includes(key)
                    return (
                      <button key={key} type="button" aria-pressed={on}
                        onClick={() => setRepeat({ ...repeat, days: on ? repeat.days.filter((x) => x !== key) : [...repeat.days, key] })}
                        className={cx('rounded-lg border px-3 py-2 text-xs font-medium', on ? 'border-blue-600 bg-blue-600 text-white' : 'border-slate-300 dark:border-slate-700')}>
                        {label}
                      </button>
                    )
                  })}
                </div>
                <Field label="Şu tarihe kadar" hint="Her gün için ayrı görev açılır; istediğin haftayı sonra taşıyabilir ya da silebilirsin.">
                  <input type="date" value={repeat.until} min={f.taskDate} onChange={(e) => setRepeat({ ...repeat, until: e.target.value })} required />
                </Field>
              </>
            )}
          </div>
        )}
        <div className="col-span-2 flex justify-end gap-2">
          <Button type="button" variant="secondary" onClick={onClose}>Vazgeç</Button>
          <Button type="submit" disabled={busy || (!state.edit && repeat.on && repeat.days.length === 0)}>Kaydet</Button>
        </div>
      </form>
    </Modal>
  )
}
