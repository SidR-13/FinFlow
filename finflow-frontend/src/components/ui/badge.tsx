import { cn } from '@/lib/utils'

type PaymentStatus =
  | 'PENDING'
  | 'PROCESSING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'REFUNDED'
  | 'PARTIALLY_REFUNDED'

type WebhookStatus = 'PENDING' | 'DELIVERED' | 'FAILED' | 'DEAD_LETTER'

const paymentStatusStyles: Record<PaymentStatus, string> = {
  PENDING:            'bg-amber-50 text-amber-700 border-amber-200',
  PROCESSING:         'bg-blue-50 text-blue-700 border-blue-200',
  SUCCEEDED:          'bg-emerald-50 text-emerald-700 border-emerald-200',
  FAILED:             'bg-red-50 text-red-700 border-red-200',
  REFUNDED:           'bg-slate-100 text-slate-600 border-slate-200',
  PARTIALLY_REFUNDED: 'bg-violet-50 text-violet-700 border-violet-200',
}

const webhookStatusStyles: Record<WebhookStatus, string> = {
  PENDING:     'bg-amber-50 text-amber-700 border-amber-200',
  DELIVERED:   'bg-emerald-50 text-emerald-700 border-emerald-200',
  FAILED:      'bg-red-50 text-red-700 border-red-200',
  DEAD_LETTER: 'bg-rose-100 text-rose-800 border-rose-300',
}

const paymentStatusLabels: Record<PaymentStatus, string> = {
  PENDING:            'Pending',
  PROCESSING:         'Processing',
  SUCCEEDED:          'Succeeded',
  FAILED:             'Failed',
  REFUNDED:           'Refunded',
  PARTIALLY_REFUNDED: 'Partial Refund',
}

interface PaymentBadgeProps {
  status: PaymentStatus
  className?: string
}

export function PaymentStatusBadge({ status, className }: PaymentBadgeProps) {
  return (
    <span
      className={cn(
        'inline-flex items-center px-2 py-0.5 rounded-full text-xs font-semibold border',
        paymentStatusStyles[status] ?? 'bg-slate-100 text-slate-600 border-slate-200',
        className,
      )}
    >
      {paymentStatusLabels[status] ?? status}
    </span>
  )
}

interface WebhookBadgeProps {
  status: WebhookStatus
  className?: string
}

export function WebhookStatusBadge({ status, className }: WebhookBadgeProps) {
  return (
    <span
      className={cn(
        'inline-flex items-center px-2 py-0.5 rounded-full text-xs font-semibold border',
        webhookStatusStyles[status] ?? 'bg-slate-100 text-slate-600 border-slate-200',
        className,
      )}
    >
      {status === 'DEAD_LETTER' ? 'Dead Letter' : status.charAt(0) + status.slice(1).toLowerCase()}
    </span>
  )
}

interface FraudScoreBadgeProps {
  score: number
  className?: string
}

export function FraudScoreBadge({ score, className }: FraudScoreBadgeProps) {
  const style =
    score >= 80 ? 'bg-red-50 text-red-700 border-red-200' :
    score >= 50 ? 'bg-amber-50 text-amber-700 border-amber-200' :
                  'bg-emerald-50 text-emerald-700 border-emerald-200'

  return (
    <span
      className={cn(
        'inline-flex items-center px-2 py-0.5 rounded-full text-xs font-semibold border tabular',
        style,
        className,
      )}
    >
      {score}
    </span>
  )
}
