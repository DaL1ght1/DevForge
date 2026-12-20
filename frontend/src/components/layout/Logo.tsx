export function LogoMark({ className }: { className?: string }) {
  return (
    <svg viewBox="0 0 28 28" fill="none" aria-hidden className={className}>
      <path
        d="M4 4h14l6 6v14H4z"
        stroke="var(--cyan)"
        strokeWidth="1.6"
        strokeLinejoin="round"
      />
      <path
        d="M18 4v6h6"
        stroke="var(--cyan)"
        strokeWidth="1.6"
        strokeLinejoin="round"
      />
      <rect x="9" y="13" width="9" height="7" rx="1" fill="var(--signal)" />
      <path
        d="M2 24h4M22 26v-2"
        stroke="var(--cyan)"
        strokeWidth="1.2"
        opacity="0.6"
      />
    </svg>
  );
}

export function Wordmark({ className }: { className?: string }) {
  return (
    <span className={className}>
      <span className="font-condensed text-[22px] font-extrabold leading-none tracking-tight text-ink">
        DevForge
      </span>
    </span>
  );
}
