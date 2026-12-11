import { useState } from 'react'
import { Link } from 'react-router-dom'
import { formatDate, formatMontantMGA } from '@/utils/format'
import { messageErreur } from '@/constants/messages'
import { telechargerBlob } from '@/utils/telechargement'
import { Can } from '@/components/shared/Can'
import { FlashAlert } from '@/components/ui'
import { SelectionContactsCopieModal } from '@/features/administration'
import { paiementsApi } from '../services/paiements.service'
import type { Paiement } from '../types'
import { ModePill } from './PaiementsTable'

/** Historique des règlements enregistrés. */
export function HistoriqueTable({ items }: { items:Paiement[] }) {
  const [erreur, setErreur] = useState<string | null>(null)
  const [succes, setSucces] = useState<string | null>(null)
  const [envoiEnCours, setEnvoiEnCours] = useState<number | null>(null)
  const [envoiEnAttente, setEnvoiEnAttente] = useState<Paiement | null>(null)

  if (items.length === 0)
    return <div className="card-pad text-muted">Aucun paiement trouvé.</div>

  async function telechargerRecu(paiement: Paiement) {
    setErreur(null)
    try {
      const recu = await paiementsApi.telechargerRecu(paiement.id)
      telechargerBlob(recu, `recu-${paiement.referencePaiement}.pdf`)
    } catch {
      setErreur(`Téléchargement du reçu ${paiement.referencePaiement} impossible.`)
    }
  }

  async function envoyerEmail(paiement: Paiement, contactPersonnelIds: number[]) {
    setErreur(null)
    setSucces(null)
    setEnvoiEnCours(paiement.id)
    try {
      const reponse = await paiementsApi.envoyerEmail(paiement.id, contactPersonnelIds)
      setSucces(`${paiement.referencePaiement} : ${reponse.message}`)
    } catch (err) {
      setErreur(messageErreur(err))
    } finally {
      setEnvoiEnCours(null)
    }
  }

  return (
    <>
      {erreur && (
        <div className="card-pad">
          <FlashAlert tone="danger" onClose={() => setErreur(null)}>
            {erreur}
          </FlashAlert>
        </div>
      )}
      {succes && (
        <div className="card-pad">
          <FlashAlert tone="success" onClose={() => setSucces(null)}>
            {succes}
          </FlashAlert>
        </div>
      )}
    <table className="table">
      <thead>
        <tr>
          <th>Référence</th>
          <th>Demande</th>
          <th>Client</th>
          <th>Date</th>
          <th>Montant</th>
          <th>Mode de paiement</th>
          <th>Utilisateur</th>
          <th>Réf. virement</th>
          <th>Banque</th>
          <th>N° chèque</th>
          <th>Détail</th>
          <th>Reçu</th>
        </tr>
      </thead>
      <tbody>
        {items.map((p) => (
          <tr key={p.id}>
            <td className="fw-700">{p.referencePaiement}</td>
            <td className="text-secondary">{p.referenceDemande}</td>
            <td>{p.nomSociete ?? '—'}</td>
            <td className="text-secondary">{formatDate(p.datePaiement)}</td>
            <td className="cell-number fw-700">{formatMontantMGA(p.montantPaye)}</td>
            <td>
              <ModePill code={p.libelleMode} />
            </td>
            <td>{p.createdByName ?? '—'}</td>
            <td className="text-secondary">{p.referenceVirement ?? '—'}</td>
            <td className="text-secondary">{p.banque ?? '—'}</td>
            <td className="text-secondary">{p.numeroCheque ?? '—'}</td>
            <td>
              <Link
                to={`/paiements/historique/${encodeURIComponent(p.referencePaiement)}`}
                className="btn-link"
              >
                Voir détail ›
              </Link>
            </td>
            <td>
              <div style={{ display: 'flex', gap: 8 }}>
                <Can permission="DOCUMENT_PAIEMENT_VIEW">
                  <button
                    type="button"
                    className="btn-link success"
                    onClick={() => void telechargerRecu(p)}
                  >
                    PDF ›
                  </button>
                </Can>
                <button
                  type="button"
                  className="btn-link"
                  disabled={envoiEnCours === p.id}
                  onClick={() => setEnvoiEnAttente(p)}
                  title="Envoyer la facture liée et le reçu par e-mail au client"
                >
                  {envoiEnCours === p.id ? 'Envoi…' : 'E-mail ›'}
                </button>
              </div>
            </td>
          </tr>
        ))}
      </tbody>
    </table>
    <SelectionContactsCopieModal
      open={envoiEnAttente !== null}
      titre="Envoyer le paiement par e-mail"
      envoiEnCours={envoiEnCours !== null}
      onAnnuler={() => setEnvoiEnAttente(null)}
      onConfirmer={(ids) => {
        const paiement = envoiEnAttente
        setEnvoiEnAttente(null)
        if (paiement) void envoyerEmail(paiement, ids)
      }}
    />
    </>
  )
}