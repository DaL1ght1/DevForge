import Link from "next/link";
import { LogoMark, Wordmark } from "@/components/layout/Logo";
import { ThemeToggle } from "@/components/layout/ThemeToggle";

const TREE = [
  { depth: 0, name: "orders-service/", dir: true },
  { depth: 1, name: ".github/workflows/ci.yml" },
  { depth: 1, name: "src/main/java/com/acme/orders/", dir: true },
  { depth: 2, name: "OrdersApplication.java" },
  { depth: 2, name: "config/KafkaConfig.java" },
  { depth: 1, name: "src/main/resources/application.yaml" },
  { depth: 1, name: "compose.yaml" },
  { depth: 1, name: "Dockerfile" },
  { depth: 1, name: "pom.xml" },
];

function Drawing() {
  return (
    <svg
      viewBox="0 0 560 420"
      className="h-auto max-h-[42vh] w-full max-w-[560px] text-cyan"
      role="img"
      aria-label="Drawing of a template being turned into a repository file tree"
    >
      <g
        className="auth-draw"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.25"
      >
        <rect pathLength={1} x="12" y="40" width="170" height="112" rx="3" />
        <path pathLength={1} d="M12 72h170" />
        <path d="M182 96h58" strokeDasharray="4 4" />
        <path pathLength={1} d="M232 90l8 6-8 6" />
        <path
          pathLength={1}
          d="M12 168v14M182 168v14M12 175h170"
          opacity="0.6"
        />
        <rect pathLength={1} x="248" y="20" width="300" height="276" rx="3" />
        <path pathLength={1} d="M248 52h300" />
        {TREE.map((_, i) => {
          const y = 76 + i * 25;
          const x = 268 + TREE[i].depth * 18;
          return i === 0 ? null : (
            <path
              pathLength={1}
              key={i}
              d={`M${x - 10} ${y - 18}v12h8`}
              opacity="0.55"
            />
          );
        })}
        <path pathLength={1} d="M560 20v276M556 20h8M556 296h8" opacity="0.6" />
      </g>
      <g fill="currentColor" className="auth-ink">
        <text x="24" y="61" fontSize="12" fontWeight="600">
          template.yaml
        </text>
        <text x="24" y="96" fontSize="11" className="font-mono" opacity="0.85">
          language: java
        </text>
        <text x="24" y="114" fontSize="11" className="font-mono" opacity="0.85">
          framework: spring-boot
        </text>
        <text
          x="24"
          y="132"
          fontSize="11"
          className="font-mono"
          fill="var(--signal-text)"
        >
          features: [kafka]
        </text>
        <text x="64" y="196" fontSize="10" opacity="0.7">
          1 template
        </text>
        <text x="260" y="41" fontSize="12" fontWeight="600">
          github.com/acme/orders-service
        </text>
        {TREE.map((t, i) => (
          <text
            key={t.name}
            x={262 + t.depth * 18}
            y={76 + i * 25}
            fontSize="11"
            className="font-mono"
            fontWeight={t.dir ? 600 : 400}
            opacity={t.dir || t.name.includes("Kafka") ? 1 : 0.85}
            fill={t.name.includes("Kafka") ? "var(--signal-text)" : undefined}
          >
            {t.name}
          </text>
        ))}
        <text
          x="522"
          y="162"
          fontSize="10"
          opacity="0.7"
          transform="rotate(90 522 162)"
        >
          1 repository
        </text>
      </g>
      <g className="auth-ink" fontSize="10" fill="currentColor">
        <rect
          x="348"
          y="324"
          width="200"
          height="72"
          fill="none"
          stroke="currentColor"
        />
        <path d="M348 348h200M448 348v48" stroke="currentColor" />
        <text x="356" y="340" fontWeight="600">
          DevForge
        </text>
        <text x="356" y="364" opacity="0.7">
          Sheet
        </text>
        <text x="356" y="384">
          Service repository
        </text>
        <text x="456" y="364" opacity="0.7">
          Scale
        </text>
        <text x="456" y="384">
          1 : 1
        </text>
      </g>
    </svg>
  );
}

export function AuthFrame({
  title,
  intro,
  children,
}: {
  title: string;
  intro: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <div className="grid min-h-screen lg:grid-cols-[minmax(0,1.15fr)_minmax(420px,1fr)]">
      <section className="sheet relative hidden overflow-hidden border-r border-line lg:flex lg:flex-col lg:justify-between lg:gap-8 lg:p-12">
        <Link href="/login" className="flex items-center gap-2.5">
          <LogoMark className="size-8" />
          <Wordmark />
        </Link>
        <div className="space-y-8">
          <h1 className="font-condensed max-w-[13ch] text-[clamp(2.75rem,min(4.6vw,8vh),4.75rem)] font-extrabold leading-[0.92] text-ink">
            Pick a template. Get a repository.
          </h1>
          <Drawing />
        </div>
        <p className="max-w-md text-sm leading-relaxed text-ink-2">
          DevForge builds the project from a template you choose, with the
          options you pick, and pushes it to your GitHub account or
          organization.
        </p>
      </section>
      <main className="flex flex-col px-6 py-8 sm:px-12">
        <div className="flex items-center justify-between lg:justify-end">
          <Link href="/login" className="flex items-center gap-2 lg:hidden">
            <LogoMark className="size-7" />
            <Wordmark />
          </Link>
          <ThemeToggle />
        </div>
        <div className="mx-auto my-auto w-full max-w-sm py-10">
          <h2 className="font-condensed text-4xl font-bold leading-none text-ink">
            {title}
          </h2>
          <div className="mt-3 text-[15px] text-ink-2">{intro}</div>
          <div className="mt-8">{children}</div>
        </div>
      </main>
    </div>
  );
}
