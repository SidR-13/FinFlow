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
  SUCCEEDED:          'bg-green-50 text-green-700 border-green-200',
  FAILED:             'bg-red-50 text-red-700 border-red-200',
  REFUNDED:           'bg-slate-100 text-slate-600 border-slate-200',
  PARTIALLY_REFUNDED: 'bg-violet-50 text-violet-700 border-violet-200',
}

const webhookStatusStyles: Record<WebhookStatus, string> = {
  PENDING:    'bg-amber-50 text-amber-700 border-amber-200',
  DELIVERED:  'bg-green-50 text-green-700 border-green-200',
  FAILED:     'bg-red-50 text-red-700 border-red-200',
  DEAD_LETTER:'bg-slate-100 text-slate-600 border-slate-200',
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
        'inline-flex items-center px-2 py-0.5 rounded text-xs font-medium border',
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
        'inline-flex items-center px-2 py-0.5 rounded text-xs font-medium border',
        webhookStatusStyles[status] ?? 'bg-slate-100 text-slate-600 border-slate-200',
        className,
      )}
    >
      {status.replace('_', ' ')}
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
                  'bg-green-50 text-green-700 border-green-200'

  return (
    <span
      className={cn(
        'inline-flex items-center px-2 py-0.5 rounded text-xs font-medium border tabular',
        style,
        className,
      )}
    >
      {score}
    </span>
  )
}
