import { useCallback, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'

type FlashTone = 'info' | 'success' | 'warning' | 'danger'

interface FlashAlertProps {
  tone?: FlashTone
  children: ReactNode
  /** Appelé après la disparition du message (ou au clic sur la croix). */
  onClose?: () => void
  /** Durée d'affichage en millisecondes. */
  duration?: number
}

/**
 * Message temporaire (succès, erreur d'action…) qui s'efface tout seul après
 * quelques secondes. Le minuteur est suspendu au survol et au focus pour
 * laisser le temps de lire, puis relancé à la sortie. Sans {@code onClose},
 * le message reste affiché.
 */
export function FlashAlert({ tone = 'info', children, onClose, duration = 3000 }: FlashAlertProps) {
  const [sortie, setSortie] = useState(false)
  const minuteur = useRef<number | null>(null)
  const fermer = useRef(onClose)

  useEffect(() => {
    fermer.current = onClose
  }, [onClose])

  const arreter = useCallback(() => {
    if (minuteur.current !== null) {
      window.clearTimeout(minuteur.current)
      minuteur.current = null
    }
  }, [])

  const lancer = useCallback(() => {
    arreter()
    if (!fermer.current) return
    minuteur.current = window.setTimeout(() => setSortie(true), duration)
  }, [arreter, duration])

  useEffect(() => {
    lancer()
    return arreter
  }, [lancer, arreter])

  useEffect(() => {
    if (!sortie) return
    const fin = window.setTimeout(() => fermer.current?.(), 200)
    return () => window.clearTimeout(fin)
  }, [sortie])

  return (
    <div
      className={`alert alert-${tone} alert--flash${sortie ? ' alert--sortie' : ''}`}
      role={tone === 'danger' ? 'alert' : 'status'}
      aria-live={tone === 'danger' ? 'assertive' : 'polite'}
      onMouseEnter={arreter}
      onMouseLeave={lancer}
      onFocus={arreter}
      onBlur={lancer}
    >
      <span className="alert__texte">{children}</span>
      {onClose && (
        <button
          type="button"
          className="alert__fermer"
          onClick={() => setSortie(true)}
          aria-label="Fermer le message"
        >
          ✕
        </button>
      )}
    </div>
  )
}
