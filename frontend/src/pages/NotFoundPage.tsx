import { Link } from 'react-router-dom'
import { EmptyState, PageHeader } from '../components/ui'

export default function NotFoundPage() {
  return (
    <>
      <PageHeader title="Sayfa bulunamadı" />
      <EmptyState title="Bu adreste bir sayfa yok">
        Adres yanlış yazılmış olabilir. <Link to="/" className="font-medium text-blue-600 underline">Genel Bakış'a dön</Link>.
      </EmptyState>
    </>
  )
}
