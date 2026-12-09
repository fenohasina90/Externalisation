import { useId, useState, type ReactNode } from 'react'

/** Carte dont le contenu peut être replié / déplié, affichée ouverte par défaut. */
export function CollapsibleCard({
  titre,
  children,
  id,
  ouvertParDefaut = true,
  actions,
  className = '',
}: {
  titre: string
  children: ReactNode
  id?: string
  ouvertParDefaut?: boolean
  /** Actions affichées dans l'en-tête, avant le bouton de repli. */
  actions?: ReactNode
  className?: string
}) {
  const [ouvert, setOuvert] = useState(ouvertParDefaut)
  const identifiantGenere = useId().replace(/:/g, '')
  const contenuId = id ?? `carte-${identifiantGenere}`

  return (
    <section className={`card card-pad ${className}`.trim()}>
      <div
        style={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          flexWrap: 'wrap',
          gap: 8,
          marginBottom: ouvert ? 12 : 0,
        }}
      >
        <h3 style={{ margin: 0, fontSize: 17, fontWeight: 700 }}>{titre}</h3>
        <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
        {actions}
        <button
          type="button"
          className={`btn-expand${ouvert ? ' btn-expand--ouvert' : ''}`}
          aria-expanded={ouvert}
          aria-controls={contenuId}
          onClick={() => setOuvert((v) => !v)}
        >
          <svg className="btn-expand__icone" viewBox="0 0 16 16" aria-hidden="true">
            <path
              d="M4 6l4 4 4-4"
              fill="none"
              stroke="currentColor"
              strokeWidth="1.6"
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </svg>
          <span>{ouvert ? 'Replier' : 'Déplier'}</span>
        </button>
        </div>
      </div>
      <div id={contenuId} hidden={!ouvert}>{children}</div>
    </section>
  )
}
