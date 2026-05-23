export default function FinFlowLogo({
  size = 16,
  className,
}: {
  size?: number
  className?: string
}) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 28 28"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className={className}
    >
      <path
        d="M 14 3 L 25 14 L 14 25 L 3 14 Z"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinejoin="round"
      />
      <path
        d="M 14 9 L 19 14 L 14 19 L 9 14 Z"
        fill="currentColor"
        opacity="0.55"
      />
    </svg>
  )
}
