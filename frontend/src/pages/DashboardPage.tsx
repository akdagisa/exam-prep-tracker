import { useCallback, useState } from 'react'
import { Link } from 'react-router-dom'
import { BookCheck, CalendarClock, Check, Clock, Flag, Map as MapIcon, Play, RotateCcw, Target, TrendingDown, TrendingUp } from 'lucide-react'
import { api } from '../api/client'
import { notifyTimerChanged, useAsync, usePlanChanged } from '../lib/hooks'
import { CATEGORY_COLOR, daysLabel, formatDate, formatHours, formatMinutes, formatNet, newRequestId, STUDY_TYPE_LABEL, weekdayShort } from '../lib/format'
import type { EventCategory, Plan, Task } from '../api/types'
import { VerificationBadge } from '../components/CalendarBadges'
import { Badge, Button, Card, EmptyState, ErrorBanner, Loading, PageHeader, ProgressBar, StatCard } from '../components/ui'
import { MinutesBarChart, NetTrendChart } from '../components/charts'
import { SubjectDot, TaskStatusBadge } from '../components/StatusBadges'
import { ReviewButtons } from '../components/ReviewButtons'
import { DailyQuoteCard } from '../components/DailyQuoteCard'

export default function DashboardPage() {
  const { data: d, error, loading, reload } = useAsync(api.dashboard)
  const plan = useAsync(api.plan)
  const reloadPlan = plan.reload
  usePlanChanged(useCallback(() => { void reload(); void reloadPlan() }, [reload, reloadPlan]))

  if (loading && !d) return <Loading />
  if (error) return <ErrorBanner message={error} />
  if (!d) return null

  const tc = d.topicCounts
  const weekDelta = d.thisWeekMinutes - d.lastWeekMinutes

  return (
    <>
      <PageHeader
        title="Genel Bakış"
        subtitle={`Hedef: KPSS ${d.targetExamYear} · ${formatDate(d.today, { weekday: 'long', day: 'numeric', month: 'long' })}`}
        actions={d.nextKpss ? (
          <Link to="/calendar" className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm dark:border-slate-700 dark:bg-slate-900">
            <span className="text-slate-500">{d.nextKpss.title}:</span>
            <b className="tabular-nums">{daysLabel(d.nextKpss.daysUntil)}</b>
            <VerificationBadge official={d.nextKpss.official} status={d.nextKpss.verificationStatus} />
          </Link>
        ) : undefined}
      />

      <DailyQuoteCard />
      {plan.data && <PlanStrip plan={plan.data} />}

      <div className="mb-4 grid grid-cols-1 gap-4 lg:grid-cols-2">
        <TodayCard tasks={d.todayTasks} onChanged={reload} />

        <Card title={<span className="inline-flex items-center gap-1.5"><RotateCcw size={14} /> Tekrar bekleyen konular</span>}
          action={<Link to="/analysis" className="text-xs font-medium text-blue-600 hover:underline">Analiz</Link>}>
          {d.reviewDue.length === 0 ? <EmptyState title="Tekrarı gelen konu yok" /> : (
            <ul className="divide-y divide-slate-100 dark:divide-slate-800">
              {d.reviewDue.map((t) => (
                <li key={t.id} className="flex items-center justify-between gap-2 py-2.5">
                  <div className="min-w-0">
                    <div className="truncate text-sm font-medium">{t.name}</div>
                    <div className="text-xs text-slate-500">
                      {t.subjectName}{t.nextReviewOn ? ` · tekrar: ${formatDate(t.nextReviewOn)}` : ''}
                    </div>
                  </div>
                  <ReviewButtons topicId={t.id} onReviewed={() => setTimeout(reload, 1200)} />
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard label="Bu hafta" icon={<Target size={16} />}
          value={<>{formatMinutes(d.thisWeekMinutes)}<span className="text-sm font-normal text-slate-500"> / {formatHours(d.weeklyGoalMinutes)}</span></>}
          hint={`Hedefe ulaşma %${d.goalPercent} · geçen haftaya göre ${weekDelta >= 0 ? '+' : '−'}${formatMinutes(Math.abs(weekDelta))}`}>
          <div className="mt-3"><ProgressBar value={d.goalPercent} tone={d.goalPercent >= 100 ? 'green' : 'blue'} /></div>
        </StatCard>
        <StatCard label="Toplam çalışma" icon={<Clock size={16} />} value={formatHours(d.totalMinutes)}
          hint={`Bu hafta ${d.questionsThisWeek} soru çözüldü`} />
        <StatCard label="Konular" icon={<BookCheck size={16} />}
          value={<>{tc.completed}<span className="text-sm font-normal text-slate-500"> / {tc.total} tamamlandı</span></>}
          hint={`${tc.inProgress} devam ediyor · ${tc.needsRevision} tekrar gerekli`}>
          <div className="mt-3"><ProgressBar value={tc.total ? (tc.completed / tc.total) * 100 : 0} tone="green" /></div>
        </StatCard>
        <StatCard label="Son deneme" icon={<Flag size={16} />}
          value={d.lastExam ? `${formatNet(d.lastExam.totalNet)} net` : '—'}
          hint={d.lastExam ? (
            <span className="inline-flex items-center gap-1">
              {d.lastExam.name}
              {d.netChange != null && (
                <span className={d.netChange >= 0 ? 'inline-flex items-center gap-0.5 text-emerald-600' : 'inline-flex items-center gap-0.5 text-red-600'}>
                  {d.netChange >= 0 ? <TrendingUp size={12} /> : <TrendingDown size={12} />}
                  {d.netChange >= 0 ? '+' : ''}{formatNet(d.netChange)}
                </span>
              )}
            </span>
          ) : 'Henüz deneme kaydı yok'}>
          {d.lastExam && (d.lastExam.gyNet != null || d.lastExam.gkNet != null) && (
            <div className="mt-2 text-xs tabular-nums text-slate-500">GY {formatNet(d.lastExam.gyNet)} · GK {formatNet(d.lastExam.gkNet)}</div>
          )}
        </StatCard>
      </div>

      <div className="mt-4 grid grid-cols-1 gap-4 lg:grid-cols-2">
        <Card title="Bu haftanın günleri">
          <MinutesBarChart
            goal={Math.round(d.weeklyGoalMinutes / 7)} goalLabel="Günlük ort. hedef"
            data={d.thisWeekDaily.map((p) => ({ label: weekdayShort(p.date), tooltip: formatDate(p.date, { weekday: 'long', day: 'numeric', month: 'long' }), minutes: p.minutes }))}
          />
        </Card>
        <Card title="Son 8 hafta">
          <MinutesBarChart
            goal={d.weeklyGoalMinutes} goalLabel="Haftalık hedef"
            data={d.weeklyTrend.map((w) => ({ label: formatDate(w.weekStart), tooltip: `${formatDate(w.weekStart, { day: 'numeric', month: 'long' })} haftası`, minutes: w.minutes }))}
          />
        </Card>
      </div>

      <div className="mt-4 grid grid-cols-1 gap-4 lg:grid-cols-2">
        <Card title="Deneme net gelişimi" action={<Link to="/exams" className="text-xs font-medium text-blue-600 hover:underline">Denemeler</Link>}>
          {d.netTrend.length < 2 ? <EmptyState title="Grafik için aynı türde en az 2 deneme gerekli" /> : (
            <NetTrendChart data={d.netTrend.map((p) => ({ label: formatDate(p.date), tooltip: `${p.name} · ${formatDate(p.date)}`, net: p.net }))} />
          )}
        </Card>

        <Card title={<span className="inline-flex items-center gap-1.5"><CalendarClock size={14} /> Yaklaşan önemli tarihler</span>}
          action={<Link to="/calendar" className="text-xs font-medium text-blue-600 hover:underline">Takvim</Link>}>
          {d.upcoming.length === 0 ? <EmptyState title="Önümüzdeki 60 günde kayıtlı tarih yok">Takvim sayfasından final, teslim, staj ve başvuru tarihlerini ekleyebilirsin.</EmptyState> : (
            <ul className="grid grid-cols-1 gap-x-8 gap-y-2.5 2xl:grid-cols-2">
              {d.upcoming.map((i) => (
                <li key={i.kind + i.id} className="flex items-center justify-between gap-3 text-sm">
                  <span className="flex min-w-0 items-center gap-2">
                    {i.kind === 'MILESTONE' ? <Flag size={13} className="shrink-0 text-slate-500" />
                      : <span className="h-2 w-2 shrink-0 rounded-full" style={{ backgroundColor: CATEGORY_COLOR[i.category as EventCategory] }} />}
                    <span className="truncate font-medium">{i.title}</span>
                    <VerificationBadge official={i.official} status={i.verificationStatus} />
                  </span>
                  <span className={`shrink-0 text-xs tabular-nums ${i.daysUntil < 0 ? 'text-red-600' : 'text-slate-500'}`}>
                    {formatDate(i.date)} · {i.ongoing ? 'devam ediyor' : daysLabel(i.daysUntil)}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>
    </>
  )
}

/** Yol haritasının tek bakışta özeti; ayrıntısı Çalışma Planı sayfasında. */
function PlanStrip({ plan }: { plan: Plan }) {
  const finish = plan.tempo ? plan.tempo.finish : plan.forecast.finish
  const onTime = plan.tempo ? plan.tempo.onTime : plan.forecast.onTime
  return (
    <Link to="/planner" className="mb-4 block rounded-xl border border-slate-200 bg-white px-4 py-3 text-sm shadow-sm hover:border-blue-400 dark:border-slate-800 dark:bg-slate-900">
      <span className="flex flex-wrap items-center gap-x-4 gap-y-1">
        <span className="inline-flex items-center gap-1.5 font-semibold"><MapIcon size={14} /> Yol haritası</span>
        <span className="tabular-nums">{plan.finishedTopics} / {plan.totalTopics} konu bitti</span>
        {plan.pausedOn ? <Badge tone="amber">Duraklatıldı</Badge> : <>
          <Badge tone={onTime ? 'green' : 'amber'}>{onTime ? 'Yetişiyor' : 'Hedefe yetişmiyor'}</Badge>
          {finish && <span className="text-slate-500">{plan.tempo ? 'Bu tempoyla' : 'Aksamazsa'} {formatDate(finish, { day: 'numeric', month: 'long', year: 'numeric' })}</span>}
        </>}
      </span>
      {plan.change?.canUndo && <span className="mt-1 block text-slate-500">Plan bugün yenilendi: {plan.change.lines[0]}{plan.change.lines.length > 1 ? ` (+${plan.change.lines.length - 1})` : ''}</span>}
    </Link>
  )
}

/** Uygulamayı açınca ilk soru "bugün ne yapacağım?": görevler buradan başlatılır ve tamamlanır. */
function TodayCard({ tasks, onChanged }: { tasks: Task[]; onChanged: () => Promise<void> }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function act(fn: () => Promise<unknown>) {
    setBusy(true)
    try {
      await fn()
      setError(null)
      notifyTimerChanged()
      await onChanged()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card title="Bugün ne yapacağım?" action={<Link to="/planner" className="text-xs font-medium text-blue-600 hover:underline">Plana git</Link>}>
      <ErrorBanner message={error} />
      {tasks.length === 0 ? <EmptyState title="Bugün için görev yok"><Link to="/planner" className="font-medium text-blue-600 underline">Plana görev ekle</Link> ya da <Link to="/sessions" className="font-medium text-blue-600 underline">kronometreyi başlat</Link>.</EmptyState> : (
        <ul className="divide-y divide-slate-100 dark:divide-slate-800">
          {tasks.map((t) => (
            <li key={t.id} className="flex flex-wrap items-center justify-between gap-2 py-2.5">
              <div className="min-w-0 flex-1">
                <div className="flex items-center gap-2 text-sm font-medium">
                  <SubjectDot color={t.subjectColor} />
                  <span className="truncate">{t.subjectName ?? 'Genel'}{t.topicName ? ` · ${t.topicName}` : ''}</span>
                </div>
                <div className="text-xs text-slate-500">
                  {t.startTime ? `${t.startTime.slice(0, 5)} · ` : ''}{STUDY_TYPE_LABEL[t.studyType]} · {formatMinutes(t.actualMinutes)} / {formatMinutes(t.plannedMinutes)}
                </div>
              </div>
              {t.status === 'PLANNED' ? (
                <div className="flex gap-2">
                  <Button disabled={busy} onClick={() => act(() => api.startTimer({ clientRequestId: newRequestId(), subjectId: t.subjectId, topicId: t.topicId, taskId: t.id, studyType: t.studyType }))}><Play size={15} /> Başlat</Button>
                  <Button variant="secondary" disabled={busy} onClick={() => act(() => api.setTaskStatus(t.id, 'DONE'))} aria-label="Tamamlandı olarak işaretle" title="Tamamlandı olarak işaretle"><Check size={16} /></Button>
                </div>
              ) : <TaskStatusBadge s={t.status} />}
            </li>
          ))}
        </ul>
      )}
    </Card>
  )
}
