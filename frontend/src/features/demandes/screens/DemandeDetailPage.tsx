import { Fragment, useEffect, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { Can } from '@/components/shared/Can'
import { SelectionContactsCopieModal } from '@/features/administration'
import { ConfirmDialog } from '@/components/shared/ConfirmDialog'
import { CollapsibleCard, FlashAlert, MonthPicker, Spinner } from '@/components/ui'
import { useApi } from '@/hooks/useApi'
import { http } from '@/api/http'
import { messageErreur } from '@/constants/messages'
import { useAuth } from '@/features/auth/hooks/useAuth'
import { formatDate, formatMontantMGA } from '@/utils/format'
import type { Commercial } from '@/features/commerciaux/types'
import { estTypeServiceSolo, type Service } from '@/features/services/types'
import { commerciauxApi } from '@/features/commerciaux/services/commerciaux.service'
import { servicesApi } from '@/features/services/services/services.service'
import { ServiceFormModal } from '@/features/services/components/ServiceFormModal'
import { PiecesJointes } from '@/features/documents'
import { classeSituationPaiement, getLibelleSituationPaiement, getLibelleTypePrestation } from '../constants/labels'
import { ChangerStatutModal, DemandeStepper, DossierEntrepriseDetail,
  DossierTransactionImmobiliereDetail, FactureApercuModal, StatutDemandePill } from '../components'
import type { FactureApercu } from '../components'
import type { Demande, Facture, FactureValidee, InclusionDisponible, HistoriqueDemande, HistoriqueLigne,
  LigneService, SituationFinanciere, SituationPaiement, StatutDemande } from '../types'
import { dossierVersFormulaire, type Dossier } from '../types/dossier'
import type { DossierTransactionImmobiliere } from '../types/dossierTransaction'
import {
  demandesApi,
  dossierApi,
  dossierTransactionApi,
  facturesApi,
  facturesValideesApi,
  lignesApi,
} from '../services/demandes.service'

type Onglet = 'informations' | 'services' | 'factures' | 'factures-mensuelles' | 'documents' | 'paiements'
  | 'historique' | 'dossier' | 'dossier-transaction'

const ONGLETS_VALIDES: Onglet[] = ['informations', 'services', 'factures', 'factures-mensuelles', 'documents',
  'paiements', 'historique', 'dossier', 'dossier-transaction']

/** « 2026-01 » → « Janvier 2026 ». */
const moisLabel = (isoMois: string | null | undefined): string => {
  if (!isoMois) return '—'
  const d = new Date(`${isoMois}-01T00:00:00`)
  if (Number.isNaN(d.getTime())) return isoMois
  const s = new Intl.DateTimeFormat('fr-FR', { month: 'long', year: 'numeric' }).format(d)
  return s.charAt(0).toUpperCase() + s.slice(1)
}

const LIBELLES_LIGNE: Record<string, string> = {
  VALIDE: 'Validé',
  EN_ATTENTE: 'En attente',
  EN_COURS: 'En cours',
  TERMINE: 'Terminée',
  NON_PAYEE: 'Non payé',
  PARTIEL: 'Partiel',
  PAYEE: 'Payée',
  ANNULEE: 'Annulée',
}

/** Libellé d'affichage d'une ligne (service ou désignation du débours). */
function libelleLigne(ligne: LigneService): string {
  if (ligne.categorie === 'DEBOURS') return ligne.designationDebours ?? 'Débours'
  return ligne.libelleLigne ?? ligne.nomService ?? '—'
}

/** Date du jour au format AAAA-MM-JJ (heure locale, pas UTC). */
function dateDuJour(): string {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function LignePill({ statut }: { statut: string | null }) {
  if (!statut) return <span className="pill wt">● En préparation</span>
  const classe =
    statut === 'EN_COURS' ? 'pill info'
    : statut === 'TERMINE' || statut === 'VALIDE' || statut === 'PAYEE' ? 'pill ok'
    : statut === 'ANNULEE' ? 'pill danger'
    : statut === 'PARTIEL' || statut === 'NON_PAYEE' ? 'pill warning'
    : 'pill wt'
  return <span className={classe}>● {LIBELLES_LIGNE[statut] ?? statut}</span>
}

/** Détail d'une demande multi-services branché sur l'API (route /demandes/:reference). */
export function DemandeDetailPage() {
  const { reference } = useParams<{ reference: string }>()
  const { hasPermission } = useAuth()
  const [paramsRecherche] = useSearchParams()
  const ongletInitial = paramsRecherche.get('onglet')
  const [onglet, setOnglet] = useState<Onglet>(
    ongletInitial !== null && (ONGLETS_VALIDES as string[]).includes(ongletInitial)
      ? (ongletInitial as Onglet)
      : 'informations',
  )
  const [editOpen, setEditOpen] = useState(false)
  const [statutOpen, setStatutOpen] = useState(false)
  const [message, setMessage] = useState<string | null>(null)
  const [erreur, setErreur] = useState<string | null>(null)
  const [traitement, setTraitement] = useState(false)
  const [envoiEmail, setEnvoiEmail] = useState<number | null>(null)
  const [envoiEnAttente, setEnvoiEnAttente] = useState<{
    titre: string
    valider: (ids: number[]) => Promise<void>
  } | null>(null)

  const { data: demande, loading, error, reload } = useApi<Demande | null>(
    () => (!reference ? Promise.resolve(null) : demandesApi.getByReference(reference)),
    [reference],
  )
  const demandeId = demande?.id
  const { data: historique, reload: reloadHistorique } = useApi<HistoriqueDemande[]>(
    () => (demandeId === undefined ? Promise.resolve([]) : demandesApi.historique(demandeId)),
    [demandeId, onglet],
  )
  const { data: factures, reload: reloadFactures } = useApi<Facture[]>(
    () => (demandeId === undefined ? Promise.resolve([]) : facturesApi.list(demandeId)),
    [demandeId, onglet],
  )

  if (loading) return <Spinner label="Chargement de la demande…" />
  if (error || !demande) {
    return (
      <div className="app-page responsables-page">
        <div className="alert alert-danger">{error ?? 'Demande introuvable.'}</div>
        <Link to="/demandes" className="btn-ghost" style={{ alignSelf: 'flex-start' }}>
          Retour à la liste
        </Link>
      </div>
    )
  }

  const modifiable = demande.statutActuel === 'EN_ATTENTE'
  const proformaValidee = (factures ?? []).some((f) => f.statut === 'VALIDEE')
  const progression =
    (demande.montantTotal ?? 0) === 0
      ? 0
      : Math.round((demande.montantPaye / (demande.montantTotal ?? 1)) * 100)

  const toutRecharger = () => {
    reload()
    reloadHistorique()
    reloadFactures()
  }

  const handleStatut = async (nouveau: StatutDemande, commentaire: string) => {
    setTraitement(true)
    setErreur(null)
    try {
      await demandesApi.changeStatut(demande.id, { statut: nouveau, commentaire: commentaire || null })
      setStatutOpen(false)
      setMessage(`Statut passé à ${nouveau}.`)
      toutRecharger()
    } catch (err) {
      setErreur(err instanceof Error ? err.message : 'Échec du changement de statut')
    } finally {
      setTraitement(false)
    }
  }

  const telechargerRecapitulatif = async () => {
    setErreur(null)
    try {
      const { data } = await http.get<Blob>(`/demandes/${demande.id}/documents/recapitulatif`, {
        responseType: 'blob',
      })
      const url = URL.createObjectURL(data)
      const a = document.createElement('a')
      a.href = url
      a.download = `recapitulatif-${demande.referenceDemande}.pdf`
      a.click()
      URL.revokeObjectURL(url)
    } catch {
      setErreur('Téléchargement du récapitulatif impossible')
    }
  }

  /** Envoi manuel des proformas + récapitulatif au client (société et responsables). */
  const envoyerEmailProforma = async (facture: Facture, contactPersonnelIds: number[]) => {
    setEnvoiEmail(facture.id)
    setErreur(null)
    setMessage(null)
    try {
      const reponse = await facturesApi.envoyerEmail(facture.id, contactPersonnelIds)
      setMessage(reponse.message)
    } catch (err) {
      setErreur(messageErreur(err))
    } finally {
      setEnvoiEmail(null)
    }
  }

  /** Envoi manuel d'une facture validée au client (société et responsables). */
  const envoyerEmailValidee = async (facture: FactureValidee, contactPersonnelIds: number[]) => {
    setEnvoiEmail(facture.id)
    setErreur(null)
    setMessage(null)
    try {
      const reponse = await facturesValideesApi.envoyerEmail(facture.id, contactPersonnelIds)
      setMessage(reponse.message)
    } catch (err) {
      setErreur(messageErreur(err))
    } finally {
      setEnvoiEmail(null)
    }
  }

  const telechargerProforma = async (facture: Facture) => {    setErreur(null)
    try {
      const { data } = await http.get<Blob>(`/factures/${facture.id}/document/proforma`, {
        responseType: 'blob',
      })
      const url = URL.createObjectURL(data)
      const a = document.createElement('a')
      a.href = url
      a.download = `${facture.referenceFacture}.pdf`
      a.click()
      URL.revokeObjectURL(url)
    } catch {
      setErreur('Téléchargement du PDF impossible')
    }
  }

  const onglets: Array<[Onglet, string]> = [
    ['informations', 'Informations'],
    ['services', `Services (${demande.lignes?.length ?? 0})`],
    ['factures', `Factures (${factures?.length ?? 0})`],
    ...((demande.lignes ?? []).some((l) => l.typePrestation === 'ABONNEMENT_MENSUEL')
      ? [['factures-mensuelles', 'Factures mensuelles'] as [Onglet, string]]
      : []),
    ...(hasPermission('DOCUMENT_DEMANDE_VIEW')
      ? [['documents', 'Documents'] as [Onglet, string]]
      : []),
    ['paiements', 'Paiements'],
    ['historique', 'Historique'],
    ...((demande.lignes ?? []).some((l) => l.typeService === 'CREATION')
      ? [['dossier', 'Dossier entreprise'] as [Onglet, string]]
      : []),
    ...((demande.lignes ?? []).some((l) => l.typeService === 'TRANSACTION_IMMOBILIERE')
      ? [['dossier-transaction', 'Dossier transaction immobilière'] as [Onglet, string]]
      : []),
  ]

  return (
    <div className="app-page responsables-page">
      <header className="page-header page-header-sticky">
        <div>
          <h1>{demande.referenceDemande}</h1>
          <p>
            <StatutDemandePill statut={demande.statutActuel} /> — {demande.nomSociete ?? 'Création d’entreprise'}
          </p>
        </div>
        <div className="actions">
          <Link to="/demandes" className="btn-ghost">
            Retour
          </Link>
          <button type="button" className="btn-ghost" onClick={() => void telechargerRecapitulatif()}>
            Récapitulatif PDF
          </button>
          {modifiable && !proformaValidee && (
            <Can permission="DEMANDE_UPDATE">
              <Link to={`/demandes/${encodeURIComponent(demande.referenceDemande)}/modifier`} className="btn-ghost">
                Modifier
              </Link>
            </Can>
          )}
          <Can permission="DEMANDE_STATUS_UPDATE">
            <button type="button" className="btn-primary" onClick={() => setStatutOpen(true)}>
              Changer le statut
            </button>
          </Can>
        </div>
      </header>

      {message && (
        <FlashAlert tone="success" onClose={() => setMessage(null)}>
          {message}
        </FlashAlert>
      )}
      {erreur && (
        <FlashAlert tone="danger" onClose={() => setErreur(null)}>
          {erreur}
        </FlashAlert>
      )}

      <DemandeStepper statut={demande.statutActuel} />

      <nav className="tabs" aria-label="Sections de la demande">
        {onglets.map(([tabId, label]) => (
          <button
            key={tabId}
            type="button"
            role="tab"
            aria-selected={onglet === tabId}
            className={`tab${onglet === tabId ? ' tab--active' : ''}`}
            onClick={() => setOnglet(tabId)}
          >
            {label}
          </button>
        ))}
      </nav>

      {onglet === 'informations' && (
        <section className="card card-pad">
          <h3 style={{ margin: '0 0 14px', fontSize: 17, fontWeight: 700 }}>
            Informations générales
          </h3>
          <div className="info-grid">
            <div className="info-item">
              <span>Référence</span>
              <b>{demande.referenceDemande}</b>
            </div>
            <div className="info-item">
              <span>Client</span>
              <b>{demande.nomSociete ?? '—'}</b>
            </div>
            <div className="info-item">
              <span>Responsable</span>
              <b>{demande.nomResponsable ?? '—'}</b>
            </div>
            <div className="info-item">
              <span>Commercial</span>
              <b>{demande.nomCommercial ?? '—'}</b>
            </div>
            <div className="info-item">
              <span>Date de demande</span>
              <b>{formatDate(demande.dateDemande)}</b>
            </div>
            <div className="info-item">
              <span>Montant total</span>
              <b>{formatMontantMGA(demande.montantTotal)}</b>
            </div>
            <div className="info-item">
              <span>Payé</span>
              <b>{formatMontantMGA(demande.montantPaye)} ({progression} %)</b>
            </div>
            <div className="info-item">
              <span>Reste à payer</span>
              <b>{formatMontantMGA(demande.resteAPayer)}</b>
            </div>
            {demande.commentaire && (
              <div className="info-item info-item--full">
                <span>Commentaire</span>
                <b>{demande.commentaire}</b>
              </div>
            )}
          </div>
        </section>
      )}

      {onglet === 'services' && (
        <ServicesTab
          demande={demande}
          onChange={() => {
            toutRecharger()
          }}
          onErreur={setErreur}
          onMessage={setMessage}
          onVoirFacturesMensuelles={() => setOnglet('factures-mensuelles')}
        />
      )}

      {onglet === 'factures' && (
        <FacturesTab
          factures={factures ?? []}
          demandeId={demande.id}
          demandeReference={demande.referenceDemande}
          traitement={traitement}
          envoiEmail={envoiEmail}
          onTelecharger={(f) => void telechargerProforma(f)}
          onEnvoyerProforma={(f) => setEnvoiEnAttente({
            titre: 'Envoyer les proformas',
            valider: (ids) => envoyerEmailProforma(f, ids),
          })}
          onEnvoyerValidee={(f) => setEnvoiEnAttente({
            titre: 'Envoyer la facture validée',
            valider: (ids) => envoyerEmailValidee(f, ids),
          })}
          onErreur={setErreur}
          onMessage={setMessage}
          onChange={toutRecharger}
        />
      )}
      {onglet === 'factures-mensuelles' && (
        <FacturesAbonnementSection
          demande={demande}
          envoiEmail={envoiEmail}
          onEnvoyerValidee={(f) => setEnvoiEnAttente({
            titre: 'Envoyer la facture du mois',
            valider: (ids) => envoyerEmailValidee(f, ids),
          })}
          onErreur={setErreur}
          onMessage={setMessage}
        />
      )}

      {onglet === 'paiements' && <PaiementsTab demande={demande} />}

      {onglet === 'documents' && (
        <PiecesJointes cible="demande" id={demande.id} titre="Pièces jointes de la demande" />
      )}

      {onglet === 'dossier' && <DossierTab demande={demande} />}

      {onglet === 'dossier-transaction' && (
        <DossierTransactionTab demande={demande} />
      )}

      {onglet === 'historique' && (
        <section className="card historique-card">
          <div className="table-scroll-container no-global-scroll">
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Date et heure</th>
                    <th>Statut</th>
                    <th>Commentaire</th>
                    <th>Utilisateur</th>
                  </tr>
                </thead>
                <tbody>
                  {(historique ?? []).map((h) => (
                    <tr key={h.id}>
                      <td className="text-secondary">{formatDate(h.createdAt)}</td>
                      <td>
                        <StatutDemandePill statut={h.statut} />
                      </td>
                      <td>{h.commentaire ?? '—'}</td>
                      <td>{h.nomUtilisateur ?? '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </section>
      )}

      <ChangerStatutModal
        open={statutOpen}
        statutActuel={demande.statutActuel}
        onClose={() => setStatutOpen(false)}
        onConfirm={(nouveau, commentaire) => void handleStatut(nouveau, commentaire)}
        enregistrement={traitement}
      />

      <ModifierDemandeModal
        open={editOpen}
        demande={demande}
        onClose={() => setEditOpen(false)}
        onSaved={() => {
          setEditOpen(false)
          setMessage('Demande modifiée.')
          toutRecharger()
        }}
        onErreur={setErreur}
      />

      <SelectionContactsCopieModal
        open={envoiEnAttente !== null}
        titre={envoiEnAttente?.titre}
        envoiEnCours={envoiEmail !== null}
        onAnnuler={() => setEnvoiEnAttente(null)}
        onConfirmer={(ids) => {
          const action = envoiEnAttente
          setEnvoiEnAttente(null)
          if (action) void action.valider(ids)
        }}
      />
    </div>
  )
}

/** Onglet Factures : aperçu d'ensemble, un seul bouton de validation (avec confirmation). */
/** Libellé affiché pour le type de facture validée. */
function pillTypeValidee(type: string): string {
  switch (type) {
    case 'DEBOURS':
      return 'Débours'
    case 'PRESTATION':
      return 'Prestation'
    case 'ABONNEMENT_MENSUEL':
      return 'Abonnement'
    case 'CREATION':
      return 'Création'
    case 'TRANSACTION_IMMOBILIERE':
      return 'Transaction'
    default:
      return 'Externalisation'
  }
}

function FacturesTab({
  factures,
  demandeId,
  demandeReference,
  traitement,
  envoiEmail,
  onTelecharger,
  onEnvoyerProforma,
  onEnvoyerValidee,
  onErreur,
  onMessage,
  onChange,
}: {
  factures: Facture[]
  demandeId: number
  demandeReference: string
  traitement: boolean
  envoiEmail: number | null
  onTelecharger: (facture: Facture) => void
  onEnvoyerProforma: (facture: Facture) => void
  onEnvoyerValidee: (facture: FactureValidee) => void
  onErreur: (message: string | null) => void
  onMessage: (message: string | null) => void
  onChange: () => void
}) {
  const [confirmValidation, setConfirmValidation] = useState(false)
  const [validationEnCours, setValidationEnCours] = useState(false)
  /** Tarif saisi par ligne service (défaut = tarif proforma). */
  const [tarifsModifies, setTarifsModifies] = useState<Record<number, number | ''>>({})
  /** Date de validation saisie manuellement (par défaut : aujourd'hui). */
  const [dateValidation, setDateValidation] = useState(dateDuJour)
  const [apercu, setApercu] = useState<FactureApercu | null>(null)
  const navigate = useNavigate()
  const { data: facturesValidees, reload: reloadValidees } = useApi<FactureValidee[]>(
    () => facturesValideesApi.list(demandeId).catch(() => []),
    [demandeId],
  )
  useEffect(() => {
    // Recharger les factures validées après chaque génération / validation / paiement.
    reloadValidees()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [factures])
  // La facture validée est affichée ici (la mensuelle 1 — la facture validée
  // elle-même — et mensuelle 2 enfant son visibles également).
  const validees = facturesValidees ?? []
  const nbSoldees = validees.filter((f) => f.resteAPayer <= 0).length
  const proformas = factures.filter((f) => f.statut === 'PROFORMA')
  const toutesLignes = factures.flatMap((f) =>
    f.lignes.map((l) => ({ ...l, referenceFacture: f.referenceFacture })),
  )
  const montantLigneFacture = (l: { tarif: number | null; tarifProforma?: number | null }): number =>
    l.tarif ?? l.tarifProforma ?? 0
  const totalApercu = toutesLignes.reduce((s, l) => s + montantLigneFacture(l), 0)
  const tarifEffectif = (l: {
    ligneServiceId: number
    tarif: number | null
    tarifProforma?: number | null
  }): number => {
    const v = tarifsModifies[l.ligneServiceId]
    return v === '' || v === undefined ? montantLigneFacture(l) : Number(v)
  }
  const totalProformas = proformas
    .flatMap((f) => f.lignes)
    .reduce((s, l) => s + tarifEffectif(l), 0)

  const handleValiderTout = async () => {
    if (!dateValidation) {
      onErreur('La date de validation est obligatoire.')
      return
    }
    setConfirmValidation(false)
    setValidationEnCours(true)
    try {
      for (const f of proformas) {
        const lignes = f.lignes.map((l) => ({
          ligneServiceId: l.ligneServiceId,
          montant: tarifEffectif(l),
        }))
        await facturesApi.valider(f.id, null, null, lignes, dateValidation)
      }
      onMessage(
        proformas.length === 1
          ? `Facture ${proformas[0].referenceFacture} validée.`
          : `${proformas.length} factures validées.`,
      )
      setTarifsModifies({})
      setDateValidation(dateDuJour())
      onChange()
    } catch (err) {
      onErreur(err instanceof Error ? err.message : 'Échec de la validation')
    } finally {
      setValidationEnCours(false)
    }
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <CollapsibleCard titre="Aperçu d'ensemble des factures" id="apercu-factures">
        {factures.length === 0 && (
          <p className="section-note">Aucune facture générée pour cette demande.</p>
        )}
        {toutesLignes.length > 0 && (
          <div className="table-scroll-container no-global-scroll">
            <div className="table-wrap">
              <table className="table">
                <thead>
                  <tr>
                    <th>Service</th>
                    <th>Tarif</th>
                    <th>Facture</th>
                  </tr>
                </thead>
                <tbody>
                  {toutesLignes.map((l) => (
                    <tr key={`${l.referenceFacture}-${l.ligneServiceId}`}>
                      <td>
                        <div className="fw-600">{l.nomService ?? l.libelleLigne ?? '—'}</div>
                        {l.nomService && l.libelleLigne && l.libelleLigne !== l.nomService && (
                          <span className="text-secondary" style={{ fontSize: 12 }}>{l.libelleLigne}</span>
                        )}
                      </td>
                      <td>{formatMontantMGA(montantLigneFacture(l))}</td>
                      <td>
                        <button
                          type="button"
                          className="btn-link"
                          onClick={() => {
                            const f = factures.find((x) => x.referenceFacture === l.referenceFacture)
                            if (f) setApercu({ kind: 'proforma', facture: f })
                          }}
                        >
                          {l.referenceFacture}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )}
        <div className="info-grid" style={{ marginTop: 8 }}>
          <div className="info-item">
            <span>Nombre de factures</span>
            <b>{factures.length}</b>
          </div>
          <div className="info-item">
            <span>Total facturé</span>
            <b>{formatMontantMGA(totalApercu)}</b>
          </div>
          <div className="info-item">
            <span>En attente de validation</span>
            <b>{proformas.length}</b>
          </div>
          <div className="info-item">
            <span>Factures validées</span>
            <b>{validees.length}</b>
          </div>
          <div className="info-item">
            <span>Factures soldées</span>
            <b style={{ color: 'var(--success)' }}>{nbSoldees}</b>
          </div>
        </div>
        {proformas.length > 0 && (
          <Can permission="FACTURE_VALIDATE">
            <div style={{ marginTop: 8 }}>
              <button
                type="button"
                className="btn-primary"
                disabled={traitement || validationEnCours}
                onClick={() => setConfirmValidation(true)}
              >
                {validationEnCours
                  ? 'Validation…'
                  : proformas.length === 1
                    ? 'Valider la facture'
                    : `Valider les ${proformas.length} factures`}
              </button>
            </div>
          </Can>
        )}
      </CollapsibleCard>

      {/* Factures validées — externalisation (GENERALE) et débours */}
      <CollapsibleCard titre="Factures validées" id="factures-validees">
        {validees.length === 0 && (
          <p className="section-note" style={{ margin: 0 }}>
            Aucune facture validée sur cette demande pour l&apos;instant.
          </p>
        )}
        {validees.length > 0 && (
          <div className="table-wrap">
            <table className="table">
              <thead>
                <tr>
                  <th>Réf. validée</th>
                  <th>Type</th>
                  <th>Ligne</th>
                  <th>Proforma</th>
                  <th>Montant</th>
                  <th>Payé / reste</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {validees.map((f) => {
                  const montantPaye = f.montantPaye ?? 0
                  const reste = f.resteAPayer ?? Math.max(f.montant - montantPaye, 0)
                  const taux = f.montant > 0 ? Math.min(100, Math.round((montantPaye / f.montant) * 100)) : 0
                  return (
                    <tr key={f.id}>
                      <td className="fw-600">
                        <button
                          type="button"
                          className="btn-link"
                          onClick={() => setApercu({ kind: 'validee', facture: f })}
                        >
                          {f.referenceFactureValidee}
                        </button>
                      </td>
                      <td>
                        <span className={f.type === 'DEBOURS' ? 'pill wt' : 'pill ok'}>
                          {pillTypeValidee(f.type)}
                        </span>
                      </td>
                      <td>
                        {f.lignes && f.lignes.length > 0 ? (
                          <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                            {f.lignes.map((l) => (
                              <div key={l.id ?? l.ligneServiceId ?? l.designation}>
                                <div className="fw-600">
                                  {l.nomService && l.nomService !== l.designation ? l.nomService : l.designation}
                                </div>
                                {/* {l.nomService && l.nomService !== l.designation && (
                                  <span className="text-secondary" style={{ fontSize: 11 }}>{l.designation}</span>
                                )} */}
                              </div>
                            ))}
                          </div>
                        ) : (
                          <div className="fw-600">{f.nomService ?? f.libelleLigne ?? '—'}</div>
                        )}
                      </td>
                      <td className="text-secondary">
                        {f.referenceFactureProforma ?? '— (facture sans proforma)'}
                      </td>
                      <td>{formatMontantMGA(f.montant)}</td>
                      <td>
                        <div className="progression">
                          <div className="progression__label">
                            <span>{formatMontantMGA(montantPaye)} payé</span>
                            <strong style={{ color: reste > 0 ? 'var(--danger)' : 'var(--success)' }}>
                              {reste > 0 ? `${formatMontantMGA(reste)} restants` : 'Soldée'}
                            </strong>
                          </div>
                          <div
                            className="trk"
                            role="progressbar"
                            aria-valuenow={taux}
                            aria-valuemin={0}
                            aria-valuemax={100}
                          >
                            <i style={{ width: `${taux}%` }} />
                          </div>
                        </div>
                      </td>
                      <td>
                        <div style={{ display: 'flex', gap: 6, justifyContent: 'flex-end', alignItems: 'center' }}>
                          {reste > 0 ? (
                            <button
                              type="button"
                              className="btn-primary"
                              onClick={() => navigate(
                                `/paiements/nouveau?demande=${encodeURIComponent(demandeReference)}&ligne=${f.ligneServiceId ?? ''}`,
                              )}
                            >
                              Encaisser
                            </button>
                          ) : (
                            <span className="pill ok">Soldée</span>
                          )}
                          <button
                            type="button"
                            className="btn-ghost"
                            disabled={envoiEmail === f.id}
                            onClick={() => onEnvoyerValidee(f)}
                            title="Envoyer cette facture par e-mail au client et à ses responsables"
                          >
                            {envoiEmail === f.id ? 'Envoi…' : 'Envoyer email'}
                          </button>
                        </div>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </CollapsibleCard>

      {factures.map((f) => (
        <section key={f.id} className="card card-pad">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
            <button
              type="button"
              className="btn-link fw-600"
              style={{ textAlign: 'left', fontSize: 'inherit', color: 'inherit' }}
              onClick={() => setApercu({ kind: 'proforma', facture: f })}
            >
              Proforma {f.referenceFacture} — {formatMontantMGA(f.montantProforma ?? f.montant)}
              {f.montantValidee != null && ` → validée ${formatMontantMGA(f.montantValidee)}`}
            </button>
            <span className={f.statut === 'VALIDEE' ? 'pill ok' : 'pill wt'}>
              ● {f.statut === 'VALIDEE' ? 'Validée' : 'Proforma'}
            </span>
          </div>
          <p className="section-note">
            Mode {f.modeFacturation === 'UNIQUE' ? 'unique' : 'par service'}
            {f.referenceFactureValidee ? ` — réf. validée : ${f.referenceFactureValidee}` : ''}
            {f.valideParNom ? ` — validée par ${f.valideParNom}` : ''}
            {f.valideLe ? ` le ${formatDate(f.valideLe.slice(0, 10))}` : ''}
          </p>
          <div style={{ display: 'flex', gap: 8, marginTop: 8 }}>
            <button type="button" className="btn-ghost" onClick={() => onTelecharger(f)}>
              Télécharger le PDF
            </button>
            <button
              type="button"
              className="btn-ghost"
              disabled={envoiEmail === f.id}
              onClick={() => onEnvoyerProforma(f)}
              title="Envoyer le récapitulatif et les proformas par e-mail au client et à ses responsables"
            >
              {envoiEmail === f.id ? 'Envoi…' : 'Envoyer email'}
            </button>
          </div>
        </section>
      ))}

      <ConfirmDialog
        open={confirmValidation}
        titre={proformas.length === 1 ? 'Valider cette facture ?' : `Valider ces ${proformas.length} factures ?`}
        message={
          proformas.length === 1
            ? `La facture ${proformas[0]?.referenceFacture ?? ''} sera validée et le service figé (ni modification, ni retrait).`
            : `Les ${proformas.length} factures proforma seront validées et les services concernés seront figés.`
        }
        details={
          proformas.length > 0 ? (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 10, marginTop: 12, maxHeight: 360, overflowY: 'auto' }}>
              <label className="field" style={{ margin: 0 }}>
                Date de validation <span className="required">*</span>
                <input
                  type="date"
                  value={dateValidation}
                  onChange={(e) => setDateValidation(e.target.value)}
                  required
                />
                
              </label>
              <p className="section-note" style={{ margin: 0, fontSize: 12 }}>
                Ajustez chaque montant validé.
              </p>
              {proformas.map((f) => {
                const totalF = f.lignes.reduce((s, l) => s + tarifEffectif(l), 0)
                return (
                  <div
                    key={f.id}
                    style={{ border: '1px solid var(--bordure, #e5e7eb)', borderRadius: 8, padding: 10 }}
                  >
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'baseline', gap: 12 }}>
                      <div>
                        <strong style={{ fontSize: 14 }}>{f.referenceFacture}</strong>
                        <span className="text-secondary"> · {f.modeFacturation === 'UNIQUE' ? 'unique' : 'par service'}</span>
                      </div>
                      <span className="text-secondary">
                        {f.lignes.length === 1 ? '1 ligne' : `${f.lignes.length} lignes`} — sous-total <b>{formatMontantMGA(totalF)}</b>
                      </span>
                    </div>
                    {f.lignes.map((l) => {
                      const vInput = tarifsModifies[l.ligneServiceId]
                      const debours = l.categorie === 'DEBOURS'
                      return (
                        <label key={l.ligneServiceId} className="field" style={{ marginTop: 8 }}>
                          <b>
                            {l.nomService ?? l.libelleLigne ?? `Service ${l.ligneServiceId}`}
                            {debours && (
                              <span className="pill wt" style={{ marginLeft: 8, fontSize: 11 }}>Débours — figé</span>
                            )}
                          </b>
                          {l.libelleLigne && (
                            <span className="text-secondary" style={{ fontSize: 11, display: 'block' }}>
                              {l.libelleLigne}
                            </span>
                          )}
                          <input
                            type="number"
                            min={0}
                            step="1"
                            value={debours ? montantLigneFacture(l) : vInput ?? montantLigneFacture(l)}
                            disabled={debours}
                            onChange={(e) =>
                              setTarifsModifies((prev) => ({
                                ...prev,
                                [l.ligneServiceId]: e.target.value === '' ? '' : Number(e.target.value),
                              }))
                            }
                          />
                          {debours && (
                            <span className="form-help">
                              Montant annoncé à la création — constaté tel quel à la validation.
                            </span>
                          )}
                        </label>
                      )
                    })}
                  </div>
                )
              })}
              <div style={{ display: 'flex', justifyContent: 'flex-end', fontWeight: 600 }}>
                Total à valider&nbsp;: <b style={{ marginLeft: 6 }}>{formatMontantMGA(totalProformas)}</b>
              </div>
            </div>
          ) : undefined
        }
        confirmer="Valider"
        ton="success"
        onAnnuler={() => {
          setConfirmValidation(false)
          setTarifsModifies({})
          setDateValidation(dateDuJour())
        }}
        onConfirmer={() => void handleValiderTout()}
      />
      <FactureApercuModal
        apercu={apercu}
        onClose={() => setApercu(null)}
      />
    </div>
  )
}
function ServicesTab({
  demande,
  onChange,
  onErreur,
  onMessage,
  onVoirFacturesMensuelles,
}: {
  demande: Demande
  onChange: () => void
  onErreur: (message: string | null) => void
  onMessage: (message: string | null) => void
  onVoirFacturesMensuelles?: () => void
}) {
  const { data: facturesValidees } = useApi<FactureValidee[]>(
    () => (demande?.id ? facturesValideesApi.list(demande.id).catch(() => []) : Promise.resolve([])),
    [demande?.id],
  )
  const [ajoutOuvert, setAjoutOuvert] = useState(false)
  const [validationDebours, setValidationDebours] = useState<LigneService | null>(null)
  const [annulationDebours, setAnnulationDebours] = useState<LigneService | null>(null)
  const [terminaisonAbo, setTerminaisonAbo] = useState<LigneService | null>(null)
  interface FactureNonSoldee {
    reference: string
    mois: string | null
    montant: number
    paye: number
    reste: number
  }
  const [blockageTerminaisonAbo, setBlockageTerminaisonAbo] = useState<{
    ligne: LigneService
    factures: FactureNonSoldee[]
    message: string | null
  } | null>(null)

  const mensuellesNonSoldees = (ligneId: number): FactureNonSoldee[] =>
    (facturesValidees ?? [])
      .filter((f) =>
        (f.mois !== null || f.type === 'ABONNEMENT_MENSUEL')
        && (f.ligneServiceId === ligneId
            || (f.lignes ?? []).some((l) => l.ligneServiceId === ligneId))
        && f.resteAPayer > 0,
      )
      .map((f) => ({
        reference: f.referenceFactureValidee,
        mois: f.mois ?? null,
        montant: f.montant,
        paye: f.montantPaye,
        reste: f.resteAPayer,
      }))
  const [edition, setEdition] = useState<LigneService | null>(null)
  const [retrait, setRetrait] = useState<LigneService | null>(null)
  const [traitement, setTraitement] = useState(false)

  const handleValiderDebours = async (montant: number, dateValidation: string) => {
    if (!validationDebours) return
    setTraitement(true)
    try {
      await lignesApi.validerMontantDebours(demande.id, validationDebours.id, {
        montantDebours: montant,
        dateValidation,
      })
      setValidationDebours(null)
      onMessage('Montant du débours validé.')
      onChange()
    } catch (err) {
      onErreur(err instanceof Error ? err.message : 'Échec de la validation du montant')
    } finally {
      setTraitement(false)
    }
  }

  const handleTerminerAbonnement = async () => {
    if (!terminaisonAbo) return
    const ligneCible = terminaisonAbo
    const nonSoldees = mensuellesNonSoldees(ligneCible.id)
    if (nonSoldees.length > 0) {
      setBlockageTerminaisonAbo({ ligne: ligneCible, factures: nonSoldees, message: null })
      setTerminaisonAbo(null)
      return
    }
    setTraitement(true)
    try {
      await lignesApi.terminerAbonnement(demande.id, ligneCible.id)
      setTerminaisonAbo(null)
      onMessage("Abonnement terminé. La demande se clôturera si tous les services sont terminés ou payés.")
      onChange()
    } catch (err) {
      // Le serveur refuse quand même (données désynchronisées) : même modale,
      // avec le message serveur en détail.
      setBlockageTerminaisonAbo({
        ligne: ligneCible,
        factures: mensuellesNonSoldees(ligneCible.id),
        message: err instanceof Error ? err.message : "Échec de la terminaison de l’abonnement",
      })
      setTerminaisonAbo(null)
    } finally {
      setTraitement(false)
    }
  }

  const handleAnnulerDebours = async () => {
    if (!annulationDebours) return
    setTraitement(true)
    try {
      await lignesApi.annulerDebours(demande.id, annulationDebours.id)
      setAnnulationDebours(null)
      onMessage('Débours annulé.')
      onChange()
    } catch (err) {
      onErreur(err instanceof Error ? err.message : 'Échec de la validation du montant')
    } finally {
      setTraitement(false)
    }
  }

  const handleRetrait = async () => {
    if (!retrait) return
    setTraitement(true)
    try {
      await lignesApi.remove(demande.id, retrait.id)
      setRetrait(null)
      onMessage('Service retiré ; facture actualisée.')
      onChange()
    } catch (err) {
      onErreur(err instanceof Error ? err.message : 'Échec du retrait')
    } finally {
      setTraitement(false)
    }
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      {(demande.lignes ?? []).map((ligne) => (
        <LigneCard
          key={ligne.id}
          demandeId={demande.id}
          ligne={ligne}
          onValiderDebours={() => setValidationDebours(ligne)}
          onAnnulerDebours={() => setAnnulationDebours(ligne)}
          onTerminerAbonnement={() => setTerminaisonAbo(ligne)}
        />
      ))}
      <LigneFormModal
        open={ajoutOuvert || edition !== null}
        ligne={edition}
        servicesPris={(demande.lignes ?? [])
          .filter((l) => l.id !== edition?.id)
          .map((l) => l.serviceId)
          .filter((id): id is number => id !== null)}
        typesPris={(demande.lignes ?? [])
          .filter((l) => l.id !== edition?.id)
          .map((l) => l.typeService)}
        onClose={() => {
          setAjoutOuvert(false)
          setEdition(null)
        }}
        onSaved={() => {
          setAjoutOuvert(false)
          setEdition(null)
          onMessage(edition ? 'Service modifié.' : 'Service ajouté ; facture actualisée.')
          onChange()
        }}
        onErreur={onErreur}
        demandeId={demande.id}
      />

      <ConfirmDialog
        open={terminaisonAbo !== null}
        titre="Terminer cet abonnement ?"
        message={`La ligne « ${terminaisonAbo?.nomService ?? 'Abonnement mensuel'} » passera à « Terminée ». La demande se clôturera automatiquement si tous les services sont terminés ou payés. Toutes ses factures du mois doivent être soldées avant de pouvoir la terminer.`}
        confirmer="Terminer"
        ton="success"
        onAnnuler={() => setTerminaisonAbo(null)}
        onConfirmer={() => void handleTerminerAbonnement()}
      />

      <ConfirmDialog
        open={blockageTerminaisonAbo !== null}
        titre="Impossible de terminer cet abonnement"
        message={`La ligne « ${blockageTerminaisonAbo?.ligne.nomService ?? 'Abonnement mensuel'} » ne peut pas être terminée : des factures du mois ne sont pas totalement réglées.`}
        confirmer="Voir les factures du mois"
        ton="primary"
        details={
          <>
            <p className="section-note" style={{ margin: '0 0 10px' }}>
              Réglez d&apos;abord les factures ci-dessous, puis réessayez.
            </p>
            {(blockageTerminaisonAbo?.factures.length ?? 0) > 0 ? (
              <ul style={{
                margin: 0,
                padding: 0,
                listStyle: 'none',
                display: 'flex',
                flexDirection: 'column',
                gap: 8,
                maxHeight: 220,
                overflowY: 'auto',
              }}>
                {blockageTerminaisonAbo?.factures.map((f) => (
                  <li key={f.reference}
                    style={{
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'baseline',
                      gap: 12,
                      borderBottom: '1px solid var(--border, #e5e7eb)',
                      paddingBottom: 8,
                    }}>
                    <span>
                      <b>{f.reference}</b>
                      <span className="text-secondary"> · {f.mois ? moisLabel(f.mois) : '—'}</span>
                      <br />
                      <span className="text-secondary" style={{ fontSize: 12 }}>
                        Payé&nbsp;: {formatMontantMGA(f.paye)}
                      </span>
                    </span>
                    <b style={{ color: 'var(--danger, #dc2626)', whiteSpace: 'nowrap' }}>
                      {formatMontantMGA(f.reste)}
                    </b>
                  </li>
                ))}
              </ul>
            ) : (
              blockageTerminaisonAbo?.message && (
                <p className="section-note" style={{ color: 'var(--danger, #dc2626)' }}>
                  {blockageTerminaisonAbo.message}
                </p>
              )
            )}
          </>
        }
        onAnnuler={() => setBlockageTerminaisonAbo(null)}
        onConfirmer={() => {
          setBlockageTerminaisonAbo(null)
          onVoirFacturesMensuelles?.()
        }}
      />

      <ConfirmDialog
        open={retrait !== null}
        titre="Retirer ce service ?"
        message={`« ${retrait?.nomService ?? ''} » sera retiré de la demande et sa contribution aux factures sera actualisée.`}
        confirmer="Retirer"
        ton="danger"
        onAnnuler={() => setRetrait(null)}
        onConfirmer={() => void handleRetrait()}
      />

      <ValiderMontantDeboursModal
        ligne={validationDebours}
        onClose={() => setValidationDebours(null)}
        onConfirm={(montant, dateValidation) => void handleValiderDebours(montant, dateValidation)}
        onErreur={onErreur}
      />

      <ConfirmDialog
        open={annulationDebours !== null}
        titre="Annuler ce débours ?"
        message={`Le débours « ${annulationDebours?.designationDebours ?? ''} » (ligne ${annulationDebours?.id ?? ''}) sera annulé. Cette action n est possible que pendant « En attente ».`}
        confirmer="Annuler le débours"
        ton="danger"
        onAnnuler={() => setAnnulationDebours(null)}
        onConfirmer={() => void handleAnnulerDebours()}
      />

            {traitement && <Spinner label="Traitement…" />}
    </div>
  )
}

function LigneCard({
  demandeId,
  ligne,
  onValiderDebours,
  onAnnulerDebours,
  onTerminerAbonnement,
}: {
  demandeId: number
  ligne: LigneService
  onValiderDebours: () => void
  onAnnulerDebours: () => void
  onTerminerAbonnement: () => void
}) {
  const navigate = useNavigate()
  const [voirHistorique, setVoirHistorique] = useState(false)
  const estDebours = ligne.categorie === 'DEBOURS'
  const estPrestationOuAbonnement = !estDebours
    && (ligne.typePrestation === 'PRESTATION' || ligne.typePrestation === 'ABONNEMENT_MENSUEL')

  return (
    <section className="card card-pad">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 }}>
        <strong>
          {estDebours
            ? `${ligne.designationDebours ?? 'Débours'} — ${formatMontantMGA(ligne.tarif ?? ligne.montantDebours ?? 0)}`
            : `${ligne.nomService ?? libelleLigne(ligne)} — ${formatMontantMGA(ligne.tarif ?? ligne.montantDebours ?? 0)}`}
        </strong>
        <div style={{ display: 'flex', gap: 6, alignItems: 'center' }}>
          <span className={`pill ${estDebours ? 'pill warning' : 'pill wt'}`}>● {estDebours ? 'Débours' : 'Externalisation'}</span>
          {!estDebours && ligne.typePrestation && (
            <span className="pill info">● {getLibelleTypePrestation(ligne.typePrestation)}</span>
          )}
          <LignePill statut={ligne.statut} />
        </div>
      </div>
      <div className="info-grid" style={{ marginTop: 8 }}>
        {estDebours ? (
          <>
            <div className="info-item">
              <span>Désignation</span>
              <b>{ligne.designationDebours ?? '—'}</b>
            </div>
            <div className="info-item">
              <span>Montant validé</span>
              <b>{ligne.montantDebours ? formatMontantMGA(ligne.montantDebours) : '— (non validé)'}</b>
            </div>
            <div className="info-item">
              <span>Payé / Reste</span>
              <b>
                {formatMontantMGA(ligne.montantPaye)} / {formatMontantMGA(ligne.resteAPayer)}
              </b>
            </div>
          </>
        ) : (
          <>
        <div className="info-item">
          <span>Payé / Reste</span>
          <b>
            {formatMontantMGA(ligne.montantPaye)} / {formatMontantMGA(ligne.resteAPayer)}
          </b>
        </div>
        <div className="info-item">
          <span>Facture</span>
          <b>{ligne.referenceFacture ?? '—'}</b>
        </div>
          </>
        )}
      </div>

      <div style={{ display: 'flex', gap: 8, marginTop: 12, flexWrap: 'wrap' }}>
        <button type="button" className="btn-ghost" onClick={() => setVoirHistorique((v) => !v)}>
          Historique {voirHistorique ? '▴' : '▾'}
        </button>
        {estDebours && ligne.statut === 'EN_ATTENTE' && (
          <Can permission="DEMANDE_STATUS_UPDATE">
            <button type="button" className="btn-primary" onClick={onValiderDebours}>
              Valider le montant
            </button>
            <button type="button" className="btn-ghost" onClick={onAnnulerDebours}>
              Annuler le débours
            </button>
          </Can>
        )}
        {estDebours && (ligne.statut === 'EN_COURS' || ligne.statut === 'PARTIEL') && (
          <Can permission="PAIEMENT_CREATE">
            <button type="button" className="btn-primary" onClick={() => navigate(`/paiements/nouveau?demande=${encodeURIComponent(ligne.referenceDemande)}&ligne=${ligne.id}`)}>
              Enregistrer un paiement
            </button>
          </Can>
        )}
        {estDebours && ligne.statut === 'PAYEE' && (
          <span className="pill ok">● Débours soldé</span>
        )}
        {ligne.typePrestation === 'ABONNEMENT_MENSUEL' && (ligne.statut === 'EN_COURS' || ligne.statut === 'PARTIEL') && (
          <Can permission="DEMANDE_STATUS_UPDATE">
            <button type="button" className="btn-ghost" onClick={onTerminerAbonnement}>
              Terminer l’abonnement
            </button>
          </Can>
        )}
        {ligne.typePrestation === 'ABONNEMENT_MENSUEL' && ligne.statut === 'TERMINE' && (
          <span className="pill ok">● Abonnement terminé</span>
        )}
      </div>

      {!estDebours && !estPrestationOuAbonnement && (
        <p className="section-note">
          Échéance/plan de paiement : sans objet — les encaissements sont liés à la facture
          validée.
        </p>
      )}
      {estPrestationOuAbonnement && (
        <p className="section-note">
          {ligne.typePrestation === 'PRESTATION'
            ? 'Prestation.'
            : 'Abonnement mensuel.'}
        </p>
      )}

      {voirHistorique && <LigneHistorique demandeId={demandeId} ligneId={ligne.id} />}

    </section>
  )
}

function LigneHistorique({ demandeId, ligneId }: { demandeId: number; ligneId: number }) {
  const { data } = useApi<HistoriqueLigne[]>(
    () => lignesApi.historique(demandeId, ligneId).catch(() => []),
    [demandeId, ligneId],
  )
  if ((data ?? []).length === 0) {
    return <p className="section-note">Aucun historique pour ce service.</p>
  }
  return (
    <div className="table-scroll-container no-global-scroll" style={{ marginTop: 8 }}>
      <div className="table-wrap">
        <table className="table">
          <thead>
            <tr>
              <th>Date et heure</th>
              <th>Statut</th>
              <th>Origine</th>
              <th>Commentaire</th>
              <th>Utilisateur</th>
            </tr>
          </thead>
          <tbody>
            {(data ?? []).map((h) => (
              <tr key={h.id}>
                <td className="text-secondary">{formatDate(h.createdAt)}</td>
                <td>
                  <LignePill statut={h.statut} />
                </td>
                <td>{h.origine === 'AUTO' ? 'Automatique' : 'Manuel'}</td>
                <td>{h.commentaire ?? '—'}</td>
                <td>{h.nomUtilisateur ?? '—'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

function LigneFormModal({
  open,
  ligne,
  demandeId,
  servicesPris,
  typesPris,
  onClose,
  onSaved,
  onErreur,
}: {
  open: boolean
  ligne: LigneService | null
  demandeId: number
  /** Identifiants déjà utilisés : masqués du select (pas de doublon). */
  servicesPris: number[]
  /** Types déjà présents : contrôle des services qui doivent rester seuls. */
  typesPris: (string | null)[]
  onClose: () => void
  onSaved: () => void
  onErreur: (message: string | null) => void
}) {
  const [serviceId, setServiceId] = useState<number | ''>('')
  const [typePrestation, setTypePrestation] = useState<'PRESTATION' | 'ABONNEMENT_MENSUEL'>('PRESTATION')
  const [tarif, setTarif] = useState('')
  const [categorie, setCategorie] = useState<'EXTERNALISATION' | 'DEBOURS'>('EXTERNALISATION')
  const [designation, setDesignation] = useState('')
  const [montantDebours, setMontantDebours] = useState('')
  const [erreur, setErreur] = useState<string | null>(null)
  const [enregistrement, setEnregistrement] = useState(false)
  const [serviceModalOpen, setServiceModalOpen] = useState(false)
  const { data: pageServices, reload: reloadServices } = useApi(
    () => servicesApi.list({ page: 0, size: 100, recherche: null }, { actif: true }),
    [open],
  )

  // Pré-remplissage à l'ouverture (montée de version sans effet de bord).
  const cle = open ? `ligne-${ligne?.id ?? 'nouvelle'}` : 'fermee'
  const [cleVue, setCleVue] = useState<string | null>(null)
  if (cleVue !== cle) {
    setCleVue(cle)
    if (open) {
      setServiceId(ligne?.serviceId ?? '')
      setTypePrestation((ligne?.typePrestation as 'PRESTATION' | 'ABONNEMENT_MENSUEL') ?? 'PRESTATION')
      setTarif(ligne?.tarif != null ? String(ligne.tarif) : '')
      setCategorie((ligne?.categorie as 'EXTERNALISATION' | 'DEBOURS') ?? 'EXTERNALISATION')
      setDesignation(ligne?.designationDebours ?? '')
      setMontantDebours(ligne?.montantDebours != null ? String(ligne.montantDebours) : '')
      setErreur(null)
    }
  }

  if (!open) return null

  const handleSaveService = async (payload: { nomService: string; description?: string | null }) => {
    const cree = await servicesApi.create({
      nomService: payload.nomService,
      typeService: 'STANDARD',
      description: payload.description ?? null,
    })
    reloadServices()
    setServiceId(cree.id)
    setServiceModalOpen(false)
  }

  const handleSubmit = async () => {
    if (categorie === 'DEBOURS') {
      if (!designation.trim()) {
        setErreur('La désignation du débours est obligatoire')
        return
      }
      if (montantDebours.trim() !== '' && Number.isNaN(Number(montantDebours))) {
        setErreur('Le montant du débours doit être un nombre')
        return
      }
      if (montantDebours.trim() !== '' && Number(montantDebours) < 0) {
        setErreur('Le montant du débours doit être positif ou nul')
        return
      }
      setEnregistrement(true)
      setErreur(null)
      try {
        if (ligne) {
          await lignesApi.update(demandeId, ligne.id, { designationDebours: designation.trim() })
        } else {
          await lignesApi.create(demandeId, {
            categorie: 'DEBOURS',
            designationDebours: designation.trim(),
            montantDebours: montantDebours.trim() !== '' ? Number(montantDebours) : null,
          })
        }
        onSaved()
      } catch (err) {
        const message = err instanceof Error ? err.message : 'Échec de la validation'
        setErreur(message)
        onErreur(message)
      } finally {
        setEnregistrement(false)
      }
      return
    }
    if (serviceId === '' && !ligne) {
      setErreur('Le service est obligatoire')
      return
    }
    if (servicesPris.includes(serviceId as number) && !ligne) {
      setErreur('Ce service est déjà présent dans la demande')
      return
    }
    if (!ligne) {
      const typeChoisi = (pageServices?.content ?? []).find((s) => s.id === serviceId)?.typeService
      if (estTypeServiceSolo(typeChoisi) && servicesPris.length > 0) {
        setErreur(
          "Un service de création d'entreprise ou de transaction immobilière ne peut pas être combiné avec d'autres services",
        )
        return
      }
      if (typesPris.some(estTypeServiceSolo)) {
        setErreur(
          'Cette demande contient déjà un service qui doit rester seul ; aucun autre service ne peut être ajouté',
        )
        return
      }
    }
    if (!tarif || Number(tarif) < 0 || Number.isNaN(Number(tarif))) {
      setErreur('Le tarif doit être positif ou nul')
      return
    }
    setEnregistrement(true)
    setErreur(null)
    try {
      if (ligne) {
        await lignesApi.update(demandeId, ligne.id, {
          tarif: Number(tarif),
          debutService: null,
          finService: null,
          typePrestation,
        })
      } else {
        await lignesApi.create(demandeId, {
          serviceId: serviceId as number,
          tarif: Number(tarif),
          debutService: null,
          finService: null,
          categorie: 'EXTERNALISATION',
          designationDebours: null,
          typePrestation,
        })
      }
      onSaved()
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Échec de l’enregistrement'
      setErreur(message)
      onErreur(message)
    } finally {
      setEnregistrement(false)
    }
  }

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div
        className="modal-card"
        style={{ maxWidth: 520 }}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label={ligne ? 'Modifier le service' : 'Ajouter un service'}
      >
        <header className="modal-header">
          <h3 className="modal-title">{ligne ? 'Modifier le service' : 'Ajouter un service'}</h3>
          <button type="button" className="btn-ghost" onClick={onClose} aria-label="Fermer">
            ✕
          </button>
        </header>
        <div className="modal-body">
          {erreur && (
            <div className="alert alert-danger" role="alert">
              {erreur}
            </div>
          )}
          <div className="form-grid form-grid--2">
            {!ligne && (
              <label className="field form-grid__full">
                Catégorie <span className="required">*</span>
                <select value={categorie} onChange={(e) => setCategorie(e.target.value as 'EXTERNALISATION' | 'DEBOURS')}>
                  <option value="EXTERNALISATION">Externalisation (service catalogue)</option>
                  <option value="DEBOURS">Débours (désignation + montant à valider)</option>
                </select>
              </label>
            )}
            {categorie === 'DEBOURS' ? (
              <>
                <label className="field form-grid__full">
                  Désignation du débours <span className="required">*</span>
                  <input value={designation} onChange={(e) => setDesignation(e.target.value)} maxLength={255} placeholder="Ex. Déplacement, timbres, divers…" />
                </label>
                {!ligne && (
                  <label className="field form-grid__full">
                    Montant du débours (MGA) — facultatif
                    <input
                      type="number"
                      min={0}
                      step="1"
                      value={montantDebours}
                      onChange={(e) => setMontantDebours(e.target.value)}
                      placeholder="Laisser vide pour valider ensuite"
                    />
                    <span className="form-help">
                      Facultatif — s&apos;il est renseigné, le débours est directement validé (aucun « Valider le montant » à faire ensuite).
                    </span>
                  </label>
                )}
              </>
            ) : (
            <>
            {!ligne && (
              <label className="field form-grid__full">
                Service <span className="required">*</span>
                <select
                  value={serviceId}
                  onChange={(e) => {
                    if (e.target.value === 'autre') {
                      setServiceModalOpen(true)
                      return
                    }
                    setServiceId(e.target.value ? Number(e.target.value) : '')
                  }}
                >
                  <option value="">— Choisir —</option>
                  {(pageServices?.content ?? [])
                    .filter((s: Service) => !servicesPris.includes(s.id))
                    .map((s: Service) => (
                      <option key={s.id} value={s.id}>
                        {s.nomService}
                      </option>
                    ))}
                  <option value="autre">Autre (créer un service)</option>
                </select>
              </label>
            )}
            {/* Tous les services (STANDARD, CREATION, TRANSACTION) acceptent les deux valeurs */}
            {categorie === 'EXTERNALISATION' && (
              <label className="field form-grid__full">
                Type de prestation <span className="required">*</span>
                <select
                  value={typePrestation}
                  onChange={(e) =>
                    setTypePrestation(e.target.value as 'PRESTATION' | 'ABONNEMENT_MENSUEL')
                  }
                >
                  <option value="PRESTATION">Prestation</option>
                  <option value="ABONNEMENT_MENSUEL">Abonnement mensuel</option>
                </select>
              </label>
            )}
            <label className="field">
              {typePrestation === 'ABONNEMENT_MENSUEL' ? 'Tarif mensuel' : 'Tarif'} (MGA) <span className="required">*</span>
              <input
                type="number"
                min={0}
                value={tarif}
                onChange={(e) => setTarif(e.target.value)}
              />
            </label>
            <span className="field" />

            </>
            )}
          </div>
          <footer className="modal-footer">
            <button type="button" className="btn-ghost" onClick={onClose} disabled={enregistrement}>
              Annuler
            </button>
            <button type="button" className="btn-primary" onClick={() => void handleSubmit()} disabled={enregistrement}>
              {enregistrement ? 'Enregistrement…' : 'Enregistrer'}
            </button>
          </footer>
        </div>
      </div>
      <ServiceFormModal
        open={serviceModalOpen}
        service={null}
        onClose={() => setServiceModalOpen(false)}
        onSave={(payload) => handleSaveService(payload as { nomService: string; description?: string | null })}
      />
    </div>
  )
}

function ValiderMontantDeboursModal({
  ligne,
  onClose,
  onConfirm,
  onErreur,
}: {
  ligne: LigneService | null
  onClose: () => void
  onConfirm: (montant: number, dateValidation: string) => void
  onErreur: (message: string | null) => void
}) {
  const [montant, setMontant] = useState('')
  const [dateValidation, setDateValidation] = useState(() => dateDuJour())
  const [erreur, setErreur] = useState<string | null>(null)

  const cle = ligne ? `valider-${ligne.id}` : 'ferme'
  const [cleVue, setCleVue] = useState<string | null>(null)
  if (cleVue !== cle) {
    setCleVue(cle)
    if (ligne) {
      setMontant('')
      setDateValidation(dateDuJour())
      setErreur(null)
    }
  }

  if (!ligne) return null

  const submit = () => {
    const valeur = Number(montant)
    if (!montant || !Number.isFinite(valeur) || valeur <= 0) {
      setErreur('Le montant doit être supérieur à 0')
      return
    }
    if (!dateValidation) {
      setErreur('La date de validation est obligatoire')
      return
    }
    if (erreur) setErreur(null)
    onConfirm(valeur, dateValidation)
    // onErreur used by parent for API failures
    void onErreur
  }

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" style={{ maxWidth: 440 }} onClick={(e) => e.stopPropagation()} role="dialog" aria-label="Valider le montant du débours">
        <header className="modal-header">
          <h3 className="modal-title">Valider le montant</h3>
          <button type="button" className="btn-ghost" onClick={onClose} aria-label="Fermer">✕</button>
        </header>
        <div className="modal-body">
          {erreur && <div className="alert alert-danger" role="alert">{erreur}</div>}
          <p className="section-note">Débours : « {ligne.designationDebours ?? ''} ». Le montant validé fait passer la ligne à « Non payé » (paiements partiel / payé ensuite).</p>
          <label className="field">
            Montant du débours (MGA) <span className="required">*</span>
            <input type="number" min={0} value={montant} onChange={(e) => setMontant(e.target.value)} placeholder="Ex. 500000" />
          </label>
          <label className="field">
            Date de validation <span className="required">*</span>
            <input
              type="date"
              value={dateValidation}
              onChange={(e) => setDateValidation(e.target.value)}
              required
            />
            <span className="form-help">Par défaut la date du jour ; modifiable pour une validation rétroactive.</span>
          </label>
          <footer className="modal-footer">
            <button type="button" className="btn-ghost" onClick={onClose}>Annuler</button>
            <button type="button" className="btn-primary" onClick={submit}>Valider le montant</button>
          </footer>
        </div>
      </div>
    </div>
  )
}

function DossierTab({ demande }: { demande: Demande }) {
  const { data: dossier, loading } = useApi<Dossier | null>(
    () => dossierApi.get(demande.id).catch(() => null),
    [demande.id],
  )

  if (loading) return <Spinner label="Chargement du dossier…" />

  const route = `/demandes/${demande.referenceDemande}/dossier-entreprise`

  if (!dossier) {
    return (
      <section className="card card-pad">
        <h3 style={{ margin: '0 0 8px', fontSize: 17, fontWeight: 700 }}>Dossier de création</h3>
        <p className="section-note">
          Aucun dossier saisi pour cette demande de création d&apos;entreprise.
        </p>
        <Can permission="DOSSIER_CREATE">
          <Link to={route} className="btn-primary">
            Saisir le dossier
          </Link>
        </Can>
      </section>
    )
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <div>
        <Can permission="DOSSIER_UPDATE">
          <Link to={route} className="btn-ghost">
            Modifier le dossier
          </Link>
        </Can>
      </div>
      <DossierEntrepriseDetail
        dossier={dossierVersFormulaire(dossier, demande.referenceDemande)}
        dateDemande={dossier.dateDemande ?? demande.dateDemande}
        numeroIM={dossier.numeroIm ?? '—'}
      />
    </div>
  )
}

/** Onglet Dossier : consultation de la fiche de transaction immobilière. */
function DossierTransactionTab({ demande }: { demande: Demande }) {
  const { data: dossier, loading } = useApi<DossierTransactionImmobiliere | null>(
    () => dossierTransactionApi.get(demande.id).catch(() => null),
    [demande.id],
  )

  if (loading) return <Spinner label="Chargement du dossier de transaction immobilière…" />

  const route = `/demandes/${demande.referenceDemande}/dossier-transaction-immobiliere`

  if (!dossier) {
    return (
      <section className="card card-pad">
        <h3 style={{ margin: '0 0 8px', fontSize: 17, fontWeight: 700 }}>
          Dossier de transaction immobilière
        </h3>
        <p className="section-note">
          Aucune fiche renseignée pour cette demande de transaction immobilière.
        </p>
        <Can permission="DOSSIER_CREATE">
          <Link to={route} className="btn-primary">
            Saisir le dossier
          </Link>
        </Can>
      </section>
    )
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <div>
        <Can permission="DOSSIER_UPDATE">
          <Link to={route} className="btn-ghost">
            Modifier le dossier
          </Link>
        </Can>
      </div>
      <DossierTransactionImmobiliereDetail dossier={dossier} />
    </div>
  )
}

/** Vue globale des paiements : situation calculée côté backend à partir des factures validées. */
function PaiementsTab({ demande }: { demande: Demande }) {
  const { data: situation, loading } = useApi<SituationFinanciere | null>(
    () => demandesApi.situationFinanciere(demande.id).catch(() => null),
    [demande.id],
  )

  if (loading || !situation) {
    return <Spinner label="Chargement de la situation financière…" />
  }

  const services = situation.services ?? []
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <section className="card card-pad">
        <h3 style={{ margin: '0 0 14px', fontSize: 17, fontWeight: 700 }}>
          Situation globale du règlement
        </h3>
        <div className="info-grid">
          <div className="info-item">
            <span>Montant facturé</span>
            <b>{formatMontantMGA(situation.montantFacture)}</b>
          </div>
          <div className="info-item">
            <span>Total payé</span>
            <b>{formatMontantMGA(situation.montantPaye)}</b>
          </div>
          <div className="info-item">
            <span>Reste à payer</span>
            <b>{formatMontantMGA(situation.resteAPayer)}</b>
          </div>
          <div className="info-item">
            <span>Services concernés</span>
            <b>{services.length}</b>
          </div>
          <div className="info-item">
            <span>Situation financière</span>
            <b>
              <span className={classeSituationPaiement(situation.situation as SituationPaiement)}>
                ● {getLibelleSituationPaiement(situation.situation)}
              </span>
            </b>
          </div>
        </div>
      </section>

      <section className="card card-pad">
        <h3 style={{ margin: '0 0 14px', fontSize: 17, fontWeight: 700 }}>Suivi par service</h3>
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Service</th>
                <th>Montant facturé</th>
                <th>Payé</th>
                <th>Reste</th>
                <th>Situation de paiement</th>
              </tr>
            </thead>
            <tbody>
              {services.length === 0 ? (
                <tr><td colSpan={5} className="text-muted">Aucun service à régler.</td></tr>
              ) : services.map((s, index) => (
                <tr key={s.ligneServiceId ?? `unique-${index}`}>
                  <td className="cell-strong">
                    {s.libelle}
                    <div className="cell-hint">{s.statutLigne ?? '—'}</div>
                  </td>
                  <td className="cell-number">{formatMontantMGA(s.montantFacture)}</td>
                  <td className="cell-number">{formatMontantMGA(s.montantPaye)}</td>
                  <td className="cell-number">{formatMontantMGA(s.resteAPayer)}</td>
                  <td>
                    <span className={classeSituationPaiement(s.situation as SituationPaiement)}>
                      ● {getLibelleSituationPaiement(s.situation)}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  )
}

function ModifierDemandeModal({
  open,
  demande,
  onClose,
  onSaved,
  onErreur,
}: {
  open: boolean
  demande: Demande
  onClose: () => void
  onSaved: () => void
  onErreur: (message: string | null) => void
}) {
  const [commercialId, setCommercialId] = useState<number | ''>('')
  const [commentaire, setCommentaire] = useState('')
  const [erreur, setErreur] = useState<string | null>(null)
  const [enregistrement, setEnregistrement] = useState(false)
  const { data: commerciaux } = useApi(
    () => commerciauxApi.list({ page: 0, size: 100, recherche: null }, { actif: true }),
    [open],
  )

  const cle = open ? `demande-${demande.id}` : 'fermee'
  const [cleVue, setCleVue] = useState<string | null>(null)
  if (cleVue !== cle) {
    setCleVue(cle)
    if (open) {
      setCommercialId(demande.commercialId ?? '')
      setCommentaire(demande.commentaire ?? '')
      setErreur(null)
    }
  }

  if (!open) return null

  const handleSubmit = async () => {
    setEnregistrement(true)
    setErreur(null)
    try {
      await demandesApi.update(demande.id, {
        commercialId: commercialId === '' ? null : commercialId,
        commentaire: commentaire.trim() || null,
      })
      onSaved()
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Échec de la modification'
      setErreur(message)
      onErreur(message)
    } finally {
      setEnregistrement(false)
    }
  }

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div
        className="modal-card"
        style={{ maxWidth: 520 }}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label="Modifier la demande"
      >
        <header className="modal-header">
          <h3 className="modal-title">Modifier la demande</h3>
          <button type="button" className="btn-ghost" onClick={onClose} aria-label="Fermer">
            ✕
          </button>
        </header>
        <div className="modal-body">
          {erreur && (
            <div className="alert alert-danger" role="alert">
              {erreur}
            </div>
          )}
          <label className="field">
            Commercial
            <select
              value={commercialId}
              onChange={(e) => setCommercialId(e.target.value ? Number(e.target.value) : '')}
            >
              <option value="">— Aucun —</option>
              {(commerciaux?.content ?? []).map((c: Commercial) => (
                <option key={c.id} value={c.id}>
                  {c.nomCommercial}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            Commentaire
            <input value={commentaire} onChange={(e) => setCommentaire(e.target.value)} />
          </label>
          <p className="section-note">
            Les services (tarifs, périodes) se modifient dans l&apos;onglet Services.
          </p>
          <footer className="modal-footer">
            <button type="button" className="btn-ghost" onClick={onClose} disabled={enregistrement}>
              Annuler
            </button>
            <button type="button" className="btn-primary" onClick={() => void handleSubmit()} disabled={enregistrement}>
              {enregistrement ? 'Enregistrement…' : 'Enregistrer'}
            </button>
          </footer>
        </div>
      </div>
    </div>
  )
}

/**
 * Section « Factures mensuelles — Abonnement » de l'onglet Factures :
 * pour un abonnement mensuel, on crée la facture du mois avant chaque paiement.
 * La facture reprend la référence de la facture proforma et celle de la demande.
 */
/**
 * Lignes d'abonnement dont on peut encore consulter les factures :
 * EN_COURS ou PARTIEL (actif), TERMINE (terminé manuellement — historique consultable),
 * en dehors des débours.
 */
function abonnementMessageLigne(ligne: LigneService): { classe: string; libelle: string } {
  if (ligne.statut === 'TERMINE') {
    return { classe: 'pill ok', libelle: 'Abonnement terminé' }
  }
  if (ligne.statut === 'PARTIEL') {
    return { classe: 'pill warning', libelle: 'Abonnement partiel' }
  }
  return { classe: 'pill info', libelle: 'Abonnement en cours' }
}

function FacturesAbonnementSection({
  demande,
  envoiEmail,
  onEnvoyerValidee,
  onErreur,
  onMessage,
}: {
  demande: Demande
  envoiEmail: number | null
  onEnvoyerValidee: (facture: FactureValidee) => void
  onErreur: (message: string | null) => void
  onMessage: (message: string | null) => void
}) {
  /** Toutes les lignes d'abonnement, même terminées : leurs factures restent consultables. */
  const abonnementLignes = (demande.lignes ?? []).filter(
    (l) => l.categorie === 'EXTERNALISATION'
      && l.typePrestation === 'ABONNEMENT_MENSUEL'
      && ['EN_COURS', 'PARTIEL', 'TERMINE'].includes(l.statut ?? ''),
  )
  const { data: facturesValidees, reload } = useApi<FactureValidee[]>(
    () => (demande?.id ? facturesValideesApi.list(demande.id).catch(() => []) : Promise.resolve([])),
    [demande?.id],
  )
  const { data: inclusionsDisponibles, reload: reloadInclusions } = useApi<InclusionDisponible[]>(
    () => (demande?.id ? facturesValideesApi.inclusionsDisponibles(demande.id).catch(() => []) : Promise.resolve([])),
    [demande?.id],
  )
  const [creationEnCours, setCreationEnCours] = useState<number | null>(null)
  const [telechargement, setTelechargement] = useState<number | null>(null)
  const [apercu, setApercu] = useState<FactureApercu | null>(null)
  const [lignesOuvertes, setLignesOuvertes] = useState<Set<number>>(new Set())
  /** Services dont le bloc de factures mensuelles est replié (ouvert par défaut). */
  const [servicesRepliees, setServicesRepliees] = useState<Set<number>>(new Set())

  function toggleServiceReplie(ligneId: number): void {
    setServicesRepliees((prev) => {
      const next = new Set(prev)
      if (next.has(ligneId)) next.delete(ligneId)
      else next.add(ligneId)
      return next
    })
  }

  function toggleLignesOuvertes(id: number): void {
    setLignesOuvertes((prev) => {
      const next = new Set(prev)
      if (next.has(id)) {
        next.delete(id)
      } else {
        next.add(id)
      }
      return next
    })
  }
  const [cible, setCible] = useState<LigneService | null>(null)
  const [dateEmission, setDateEmission] = useState(() => new Date().toISOString().slice(0, 10))
  const [moisActuel, setMoisActuel] = useState(() => new Date().toISOString().slice(0, 7))
  const [erreurDialog, setErreurDialog] = useState<string | null>(null)
  const [selectionInclusions, setSelectionInclusions] = useState<Set<number>>(new Set())
  const [mensuelleASupprimer, setMensuelleASupprimer] = useState<FactureValidee | null>(null)
  const [suppressionEnCours, setSuppressionEnCours] = useState(false)

  const ligneLabel = (l: LigneService) =>
    `${l.nomService ?? 'Abonnement'} · tarif mensuel ${formatMontantMGA(l.tarif ?? 0)}`

  // Montant appliqué dans la facture du mois : le montant validé de la ligne
  // d'abonnement (le tarif passe à cette valeur à la validation de la proforma).
  const montantFactureMensuelle = cible ? (cible.tarif ?? 0) : 0

  // Toutes les factures du mois de la demande (tous les abonnements confondus).
  const enfantsTous = (facturesValidees ?? []).filter((f) => f.type === 'ABONNEMENT_MENSUEL')
  const totalFacture = enfantsTous.reduce((s, f) => s + f.montant, 0)
  const totalPaye = enfantsTous.reduce((s, f) => s + f.montantPaye, 0)
  const totalReste = enfantsTous.reduce((s, f) => s + f.resteAPayer, 0)
  const nbRestant = enfantsTous.filter((f) => f.resteAPayer > 0).length

  const navigate = useNavigate()

  const creer = async () => {
    if (!cible) {
      return
    }
    if (!dateEmission) {
      setErreurDialog('La date d’émission est obligatoire.')
      return
    }
    if (!moisActuel) {
      setErreurDialog('Le mois facturé est obligatoire.')
      return
    }
    setCreationEnCours(cible.id)
    onErreur(null)
    onMessage(null)
    setErreurDialog(null)
    const inclusionIds = Array.from(selectionInclusions)
    try {
      const fv = await facturesValideesApi.creerFactureAbonnement(
        demande.id,
        cible.id,
        dateEmission,
        moisActuel,
        null,
        inclusionIds,
      )
      onMessage(
        `Facture du mois de ${moisLabel(moisActuel)} créée (${dateEmission}) : ${fv.referenceFactureValidee}`
        + `${fv.referenceFactureProforma ? ` (proforma ${fv.referenceFactureProforma})` : ''}`,
      )
      setCible(null)
      setSelectionInclusions(new Set())
      reload()
      reloadInclusions()
    } catch (err) {
      setErreurDialog(messageErreur(err))
    } finally {
      setCreationEnCours(null)
    }
  }

  const demanderSuppression = (fv: FactureValidee) => {
    setErreurDialog(null)
    setMensuelleASupprimer(fv)
  }

  const confirmerSuppression = async () => {
    if (!mensuelleASupprimer) {
      return
    }
    setSuppressionEnCours(true)
    onErreur(null)
    try {
      await facturesValideesApi.supprimerMensuelle(mensuelleASupprimer.id)
      onMessage(`Facture du mois ${mensuelleASupprimer.referenceFactureValidee} supprimée.`)
      setMensuelleASupprimer(null)
      reload()
      reloadInclusions()
    } catch (err) {
      onErreur(messageErreur(err))
    } finally {
      setSuppressionEnCours(false)
    }
  }

  const telecharger = async (fv: FactureValidee) => {
    setTelechargement(fv.id)
    onErreur(null)
    try {
      const { data } = await http.get<Blob>(facturesValideesApi.abonnementUrl(fv.id), {
        responseType: 'blob',
      })
      const url = URL.createObjectURL(data)
      const a = document.createElement('a')
      a.href = url
      a.download = `${fv.referenceFactureValidee}.pdf`
      a.click()
      URL.revokeObjectURL(url)
    } catch {
      onErreur('Téléchargement du PDF impossible')
    } finally {
      setTelechargement(null)
    }
  }

  if (abonnementLignes.length === 0) {
    return (
      <section className="card card-pad">
        <h3 style={{ margin: '0 0 8px', fontSize: 17, fontWeight: 700 }}>Factures mensuelles</h3>
        <p className="section-note" style={{ margin: 0 }}>
          Aucun abonnement mensuel dans cette demande.
        </p>
      </section>
    )
  }

  return (
    <section className="card card-pad">
      <h3 style={{ margin: '0 0 8px', fontSize: 17, fontWeight: 700 }}>
        Factures mensuelles — Abonnement
      </h3>
      

      {/* KPI — suivi des encaissements */}
      <div className="info-grid" style={{ marginBottom: 12 }}>
        <div className="info-item">
          <span>Factures du mois</span>
          <b>{enfantsTous.length}</b>
        </div>
        <div className="info-item">
          <span>Total facturé</span>
          <b>{formatMontantMGA(totalFacture)}</b>
        </div>
        <div className="info-item">
          <span>Déjà payé</span>
          <b style={{ color: 'var(--success)' }}>{formatMontantMGA(totalPaye)}</b>
        </div>
        <div className="info-item">
          <span>Reste à encaisser</span>
          <b style={{ color: nbRestant > 0 ? 'var(--danger)' : 'var(--success)' }}>
            {formatMontantMGA(totalReste)}
          </b>
        </div>
      </div>

      {/* Création — des abonnements actifs ; la terminée reste consultable */}
      {abonnementLignes.map((ligne) => {
        // La mensuelle 1 (la facture validée elle-même) porte son abo dans ses
        // lignes PRINCIPALE : elle est liée à ce service ici (ligne_service_id=null).
        const enfants = (facturesValidees ?? []).filter((f) =>
          f.type === 'ABONNEMENT_MENSUEL'
          && (f.ligneServiceId === ligne.id
            || (f.ligneServiceId == null
              && (f.lignes ?? []).some((l) => l.ligneServiceId === ligne.id))),
        )
        const restant = enfants.filter((f) => f.resteAPayer > 0)
        const actif = ligne.statut === 'EN_COURS' || ligne.statut === 'PARTIEL'
        const etat = abonnementMessageLigne(ligne)
        const replie = servicesRepliees.has(ligne.id)
        return (
          <div key={ligne.id}
            style={{ borderTop: '1px solid var(--border, #e5e7eb)', padding: '12px 0' }}>
            <div style={{
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              gap: 12,
              flexWrap: 'wrap',
            }}>
              <div>
                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  <b>{ligneLabel(ligne)}</b>
                  <span className={etat.classe}>● {etat.libelle}</span>
                </div>
                <div className="text-secondary" style={{ fontSize: 13 }}>
                  {enfants.length === 0
                    ? ligne.statut === 'TERMINE'
                      ? 'Aucune facture du mois créée.'
                      : 'Aucune facture du mois créée pour cet abonnement.'
                    : `${enfants.length} facture(s) du mois · ${restant.length} à régler`}
                </div>
              </div>
              <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                {enfants.length > 0 && (
                  <button
                    type="button"
                    className={`btn-expand${replie ? '' : ' btn-expand--ouvert'}`}
                    onClick={() => toggleServiceReplie(ligne.id)}
                    aria-expanded={!replie}
                    aria-controls={`mensuelles-service-${ligne.id}`}
                    aria-label={`${replie ? 'Déplier' : 'Replier'} les factures mensuelles de ${ligne.nomService ?? 'cet abonnement'}`}
                    title={`${replie ? 'Déplier' : 'Replier'} les factures du mois`}
                  >
                    <svg className="btn-expand__icone" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                      <path d="M4 6l4 4 4-4" stroke="currentColor" strokeWidth="1.8"
                        strokeLinecap="round" strokeLinejoin="round" />
                    </svg>
                    <span className="btn-expand__libelle">{replie ? 'Déplier' : 'Replier'}</span>
                    <span className="btn-expand__count">{enfants.length}</span>
                  </button>
                )}
                {actif && (
                  <Can permission="FACTURE_ABONNEMENT_CREATE">
                    <button
                      type="button"
                      className="btn-primary"
                      disabled={creationEnCours === ligne.id}
                      onClick={() => {
                        setErreurDialog(null)
                        setDateEmission(new Date().toISOString().slice(0, 10))
                        setMoisActuel(new Date().toISOString().slice(0, 7))
                        setSelectionInclusions(new Set())
                        reloadInclusions()
                        setCible(ligne)
                      }}
                    >
                      Créer la facture du mois
                    </button>
                  </Can>
                )}
              </div>
            </div>
            {enfants.length > 0 && (
              <div id={`mensuelles-service-${ligne.id}`} hidden={replie}>
              <div className="table-scroll-container no-global-scroll" style={{ marginTop: 8 }}>
                <div className="table-wrap">
                  <table className="table">
                    <thead>
                      <tr>
                        <th>Facture</th>
                        <th>Mois facturé</th>
                        <th>Émise le</th>
                        <th>Proforma</th>
                        <th>Montant</th>
                        <th>Payé</th>
                        <th>Reste</th>
                        <th></th>
                      </tr>
                    </thead>
                    <tbody>
                      {enfants.map((f) => {
                        const detailOuvert = lignesOuvertes.has(f.id)
                        return (
                        <Fragment key={f.id}>
                          <tr>
                            <td className="fw-600">
                              <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                                {(f.lignes ?? []).length > 0 && (
                                  <button
                                    type="button"
                                    className={`btn-expand${detailOuvert ? ' btn-expand--ouvert' : ''}`}
                                    onClick={() => toggleLignesOuvertes(f.id)}
                                    aria-expanded={detailOuvert}
                                    aria-controls={`lignes-facture-${f.id}`}
                                    aria-label={`${detailOuvert ? 'Replier' : 'Déplier'} les lignes de la facture (${(f.lignes ?? []).length})`}
                                    title={`${detailOuvert ? 'Replier' : 'Déplier'} les lignes de la facture`}
                                  >
                                    <svg className="btn-expand__icone" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                                      <path d="M4 6l4 4 4-4" stroke="currentColor" strokeWidth="1.8"
                                        strokeLinecap="round" strokeLinejoin="round" />
                                    </svg>
                                    <span className="btn-expand__libelle">
                                      {detailOuvert ? 'Replier' : 'Lignes'}
                                    </span>
                                    <span className="btn-expand__count">{(f.lignes ?? []).length}</span>
                                  </button>
                                )}
                                <button
                                  type="button"
                                  className="btn-link"
                                  onClick={() => setApercu({ kind: 'validee', facture: f })}
                                >
                                  {f.referenceFactureValidee}
                                </button>
                              </div>
                            </td>
                            <td>{moisLabel(f.mois)}</td>
                            <td className="text-secondary">
                              {f.valideLe ? formatDate(f.valideLe.slice(0, 10)) : '—'}
                            </td>
                            <td className="text-secondary">{f.referenceFactureProforma ?? '—'}</td>
                            <td>{formatMontantMGA(f.montant)}</td>
                            <td>{formatMontantMGA(f.montantPaye)}</td>
                            <td>{formatMontantMGA(f.resteAPayer)}</td>
                            <td>
                              <div style={{ display: 'flex', gap: 6, justifyContent: 'flex-end' }}>
                                {f.resteAPayer > 0 && demande.statutActuel !== 'TERMINEE' && demande.statutActuel !== 'ANNULEE' && (
                                  <button
                                    type="button"
                                    className="btn-primary"
                                    onClick={() => navigate(
                                      `/paiements/nouveau?demande=${encodeURIComponent(ligne.referenceDemande)}&ligne=${ligne.id}`,
                                    )}
                                  >
                                    Encaisser
                                  </button>
                                )}
                                {f.factureGeneraleId != null && f.montantPaye === 0 && demande.statutActuel !== 'TERMINEE' && demande.statutActuel !== 'ANNULEE' && (
                                  <button
                                    type="button"
                                    className="btn-ghost"
                                    style={{ color: 'var(--danger, #dc2626)' }}
                                    disabled={suppressionEnCours}
                                    onClick={() => demanderSuppression(f)}
                                  >
                                    Supprimer
                                  </button>
                                )}
                                <button
                                  type="button"
                                  className="btn-ghost"
                                  disabled={telechargement === f.id}
                                  onClick={() => void telecharger(f)}
                                >
                                  {telechargement === f.id ? '…' : 'PDF'}
                                </button>
                                <button
                                  type="button"
                                  className="btn-ghost"
                                  disabled={envoiEmail === f.id}
                                  onClick={() => onEnvoyerValidee(f)}
                                  title="Envoyer cette facture par e-mail au client et à ses responsables"
                                >
                                  {envoiEmail === f.id ? 'Envoi…' : 'Envoyer email'}
                                </button>
                              </div>
                            </td>
                          </tr>
                          {detailOuvert && (f.lignes ?? []).length > 0 && (
                            <tr id={`lignes-facture-${f.id}`}>
                              <td colSpan={9}>
                                <div style={{
                                  display: 'flex',
                                  flexDirection: 'column',
                                  gap: 8,
                                  fontSize: 13,
                                  padding: '8px 0 8px 40px',
                                  borderLeft: '3px solid var(--vert, #10b981)',
                                }}>
                                  {(() => {
                                    const principales = (f.lignes ?? []).filter((l) => l.type === 'PRINCIPALE')
                                    const rappels = (f.lignes ?? []).filter((l) => l.type === 'RAPPEL')
                                    return (
                                      <>
                                        {principales.length > 0 && (
                                          <div>
                                            <b style={{ color: 'var(--vert, #10b981)' }}>→ Cette facture</b>
                                            {principales.map((l) => (
                                              <div
                                                key={l.id}
                                                style={{ display: 'flex', justifyContent: 'space-between', gap: 12 }}
                                              >
                                                <span>
                                                  <b className="text-secondary" style={{ fontSize: 12 }}>{l.referenceDemande ?? '—'}</b>
                                                  {' · '}<b>{l.nomService ?? l.designation}</b>
                                                  {l.nomService && l.nomService !== l.designation && (
                                                    <span className="text-secondary"> · {l.designation}</span>
                                                  )}
                                                </span>
                                                <span className="fw-600">{formatMontantMGA(l.montant)}</span>
                                              </div>
                                            ))}
                                          </div>
                                        )}
                                        {rappels.length > 0 && (
                                          <div>
                                            <b style={{ color: 'var(--attention, #b45309)' }}>À titre de rappel (non inclus)</b>
                                            {rappels.map((l) => (
                                              <div
                                                key={l.id}
                                                style={{ display: 'flex', justifyContent: 'space-between', gap: 12 }}
                                              >
                                                <span>
                                                  <b className="text-secondary" style={{ fontSize: 12 }}>{l.referenceDemande ?? '—'}</b>
                                                  {' · '}<b>{l.nomService ?? l.designation}</b>
                                                  {l.nomService && l.nomService !== l.designation && (
                                                    <span className="text-secondary"> · {l.designation}</span>
                                                  )}
                                                </span>
                                                <span className="fw-600">{formatMontantMGA(l.montant)}</span>
                                              </div>
                                            ))}
                                            <p className="section-note" style={{ fontSize: 11, margin: '4px 0 0' }}>
                                              Ces factures ne sont pas comptabilisées dans le montant de la facture ci-dessus ;
                                              elles doivent être réglées chacune sur sa propre facture validée.
                                            </p>
                                          </div>
                                        )}
                                      </>
                                    )
                                  })()}
                                </div>
                              </td>
                            </tr>
                          )}
                        </Fragment>
                        )
                      })}
                    </tbody>
                  </table>
                </div>
              </div>
              </div>
            )}
          </div>
        )
      })}
      <ConfirmDialog
        open={cible !== null}
        titre="Créer la facture du mois"
        message={cible
          ? `Facture du mois pour « ${cible.nomService ?? cible.libelleLigne ?? 'Abonnement mensuel'} ». Vous pouvez reprendre des prestations / débours impayés du même client dans la même facture.`
          : ''}
        confirmer="Créer la facture"
        ton="primary"
        enCours={creationEnCours !== null}
        erreur={erreurDialog}
        details={(
          <div style={{ marginTop: 12, display: 'flex', flexDirection: 'column', gap: 12 }}>
            <label className="field">
              Date d&apos;émission <span className="required">*</span>
              <input
                type="date"
                value={dateEmission}
                onChange={(e) => setDateEmission(e.target.value)}
                required
                autoFocus
              />
            </label>
            <div className="field">
              <span className="field-label">
                Mois facturé <span className="required">*</span>
              </span>
              <MonthPicker value={moisActuel} onChange={setMoisActuel} />
            </div>
            {(inclusionsDisponibles ?? []).length > 0 && (
              <fieldset
                style={{
                  border: '1px solid var(--border, #e5e7eb)',
                  borderRadius: 8,
                  padding: 12,
                }}
              >
                <legend style={{ padding: '0 6px', fontSize: 13, color: 'var(--texte-secondaire, #6b7280)' }}>
                  Reprendre des impayés dans cette facture (même société)
                </legend>
                {(inclusionsDisponibles ?? []).map((inc) => (
                  <label
                    key={inc.ligneId}
                    style={{
                      display: 'flex',
                      gap: 8,
                      alignItems: 'baseline',
                      padding: '4px 0',
                      cursor: 'pointer',
                    }}
                  >
                    <input
                      type="checkbox"
                      checked={selectionInclusions.has(inc.ligneId)}
                      onChange={() => {
                        setSelectionInclusions((prev) => {
                          const next = new Set(prev)
                          if (next.has(inc.ligneId)) {
                            next.delete(inc.ligneId)
                          } else {
                            next.add(inc.ligneId)
                          }
                          return next
                        })
                      }}
                    />
                    <span>
                      <b>{inc.designation}</b>
                      <span className="text-secondary"> · {inc.referenceDemande}</span>
                      <br />
                      <span className="text-secondary">
                        reste dû : {formatMontantMGA(inc.reste)}
                      </span>
                    </span>
                  </label>
                ))}
                <div style={{ marginTop: 10, fontWeight: 600 }}>
                  Total de la facture :{' '}
                  <b>
                    {formatMontantMGA(
                      montantFactureMensuelle +
                        (inclusionsDisponibles ?? [])
                          .filter((inc) => selectionInclusions.has(inc.ligneId))
                          .reduce((somme, inc) => somme + inc.reste, 0),
                    )}
                  </b>
                </div>
              </fieldset>
            )}
            {(inclusionsDisponibles ?? []).length === 0 && (
              <p className="section-note" style={{ margin: 0 }}>
                Aucun impayé prestation / débours pour les demandes en cours de ce client.
              </p>
            )}
          </div>
        )}
        onAnnuler={() => {
          setCible(null)
          setErreurDialog(null)
          setSelectionInclusions(new Set())
        }}
        onConfirmer={() => void creer()}
      />

      <div style={{ marginTop: 14, display: 'flex', justifyContent: 'flex-end' }}>
        <Link to={`/paiements/historique`} className="btn-link">
          Voir l&apos;historique des paiements ›
        </Link>
      </div>

      <FactureApercuModal
        apercu={apercu}
        onClose={() => setApercu(null)}
      />

      <ConfirmDialog
        open={mensuelleASupprimer !== null}
        titre="Supprimer la facture du mois ?"
        message={mensuelleASupprimer
          ? `La facture ${mensuelleASupprimer.referenceFactureValidee} (${formatMontantMGA(mensuelleASupprimer.montant)}) sera supprimée définitivement. Aucun paiement n'y a été enregistré. Cette action est irréversible.`
          : ''}
        confirmer={suppressionEnCours ? 'Suppression…' : 'Supprimer'}
        ton="danger"
        onAnnuler={() => setMensuelleASupprimer(null)}
        onConfirmer={() => void confirmerSuppression()}
      />
    </section>
  )
}
