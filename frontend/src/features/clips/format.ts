import i18n from '../../shared/i18n'

const locale = () => (i18n.language === 'ar' ? 'ar-EG-u-nu-latn' : 'en')

export function formatBytes(bytes: number): string {
  if (bytes <= 0) return '0 KB'
  const mb = bytes / (1024 * 1024)
  const format = new Intl.NumberFormat(locale(), { maximumFractionDigits: mb < 10 ? 1 : 0 })
  if (mb < 1) return `${format.format(Math.max(1, Math.round(bytes / 1024)))} KB`
  return `${format.format(mb)} MB`
}

export function formatDuration(ms: number): string {
  const total = Math.round(ms / 1000)
  const minutes = Math.floor(total / 60)
  const seconds = String(total % 60).padStart(2, '0')
  return `${minutes}:${seconds}`
}

export function formatDate(iso: string): string {
  return new Intl.DateTimeFormat(locale(), { dateStyle: 'medium' }).format(new Date(iso))
}
