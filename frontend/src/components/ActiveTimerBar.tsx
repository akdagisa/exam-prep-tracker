import { Link, useLocation } from 'react-router-dom'
import { Timer } from 'lucide-react'
import { api } from '../api/client'
import { STUDY_TYPE_LABEL } from '../lib/format'
import { useAsync, useElapsed, useTimerChanged } from '../lib/hooks'

/** Çalışan kronometreyi her sayfada gösterir (Çalışma Oturumları hariç: orada zaten büyük hali var). */
export function ActiveTimerBar() {
  const { pathname } = useLocation()
  const { data: active, reload } = useAsync(api.activeTimer, [pathname])
  useTimerChanged(reload)
  const elapsed = useElapsed(active?.startedAt)
  if (!active || pathname === '/sessions') return null
  return (
    <Link to="/sessions"
      className="no-print sticky top-[72px] z-20 mb-4 flex items-center gap-3 rounded-lg bg-blue-600 px-4 py-2.5 text-sm text-white shadow-md hover:bg-blue-700 lg:top-4">
      <Timer size={18} className="shrink-0" />
      <span className="font-mono font-semibold tabular-nums">{elapsed}</span>
      <span className="min-w-0 flex-1 truncate">{active.subjectName ?? 'Genel'}{active.topicName ? ` · ${active.topicName}` : ''} · {STUDY_TYPE_LABEL[active.studyType]}</span>
      <span className="shrink-0 font-medium underline">Bitir</span>
    </Link>
  )
}
