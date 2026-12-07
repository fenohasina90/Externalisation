import { useEffect, useMemo, useState } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { FormEtapes } from '@/components/shared/FormEtapes'
import {
  RecapitulatifForm,
  type SectionRecapitulatif,
} from '@/components/shared/RecapitulatifForm'
import { Autocomplete, RichTextView } from '@/components/ui'
import { useApi } from '@/hooks/useApi'
import { formatDate, formatMontantMGA } from '@/utils/format'
import { http } from '@/api/http'
import { telechargerBlob } from '@/utils/telechargement'
import { descriptionEnTexte } from '@/utils/htmlDescription'
import type { ApiPage } from '@/types'
import type { CreateSocietePayload, Societe } from '@/features/clients/types'
import type { Commercial } from '@/features/commerciaux/types'
import type { Responsable } from '@/features/responsables/types'
import {
  estTypeServiceSolo,
  type Domaine,
  type Service,
} from '@/features/services/types'
import { clientsApi } from '@/features/clients/services/clients.service'
import { commerciauxApi } from '@/features/commerciaux/services/commerciaux.service'
import { responsablesApi } from '@/features/responsables/services/responsables.service'
import { domainesApi, servicesApi } from '@/features/services/services/services.service'
import { ClientFormModal } from '@/features/clients/components/ClientFormModal'
import { ResponsableFormModal } from '@/features/responsables/components/ResponsableFormModal'
import { ServiceFormModal } from '@/features/services/components/ServiceFormModal'
import { SelectionFichiers, documentsApi } from '@/features/documents'
import type { PieceJointe } from '@/features/documents/types'
import type { Demande, ModeFacturation } from '../types'
import type { Facture } from '../types'
import { demandesApi, facturesApi, lignesApi } from '../services/demandes.service'

const OPTION_CREATION = 'creation'
const LABEL_CREATION = "Création d'entreprise (sans société)"
const OPTION_SERVICE_AUTRE = 'autre'

interface LigneSaisie {
  /** Identifiant existant en mode modification (absent pour une nouvelle ligne). */
  id?: number
  categorie: 'EXTERNALISATION' | 'DEBOURS'
  serviceId: number | ''
  domaineId: string
  tarif: string
  designationDebours: string
  /** Montant du débours saisi à la création (optionnel). */
  montantDebours: string
  /** STANDARD : PRESTATION ou ABONNEMENT_MENSUEL. */
  typePrestation: string
}

const LIGNE_VIDE: LigneSaisie = {
  categorie: 'EXTERNALISATION',
  serviceId: '',
  domaineId: '',
  tarif: '',
  designationDebours: '',
  montantDebours: '',
  typePrestation: 'PRESTATION',
}

/**
 * Nouvelle demande multi-services branchée sur l'API :
 * étape 1 (client, responsable, commercial, date, mode de facturation),
 * étape 2 (une ou plusieurs lignes service + tarif).
 */
export function NouvelleDemandePage() {
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const { reference: referenceEdit } = useParams<{ reference: string }>()
  const estModification = Boolean(referenceEdit)
  const [demandeId, setDemandeId] = useState<number | null>(null)
  const [piceJointesExistantes, setPiceJointesExistantes] = useState<PieceJointe[]>([])
  const [pjSupprimees, setPjSupprimees] = useState<number[]>([])
  const [idsLignesInitiales, setIdsLignesInitiales] = useState<number[]>([])
  const [lignesInitiales, setLignesInitiales] = useState<LigneSaisie[]>([])

  const { data: demandeExistante } = useApi<Demande | null>(
    () => (referenceEdit ? demandesApi.getByReference(referenceEdit).catch(() => null) : Promise.resolve(null)),
    [referenceEdit],
  )
  const { data: facturesExistantes } = useApi<Facture[]>(
    () => (demandeId ? facturesApi.list(demandeId).catch(() => []) : Promise.resolve([])),
    [demandeId],
  )
  const { data: piceJointes } = useApi<PieceJointe[]>(
    () => (demandeId ? documentsApi.listByDemande(demandeId).catch(() => []) : Promise.resolve([])),
    [demandeId],
  )

  const [societeId, setSocieteId] = useState<number | null>(
    params.get('societeId') ? Number(params.get('societeId')) : null,
  )
  const [clientTexte, setClientTexte] = useState('')
  const [creationSansSociete, setCreationSansSociete] = useState(false)
  const [responsableId, setResponsableId] = useState<number | null>(null)
  const [responsableTexte, setResponsableTexte] = useState('')
  const [commercialId, setCommercialId] = useState<number | ''>('')
  const [dateDemande, setDateDemande] = useState(() => new Date().toISOString().slice(0, 10))
  const [commentaire, setCommentaire] = useState('')
  const [mode, setMode] = useState<ModeFacturation>('PAR_SERVICE')
  const [lignes, setLignes] = useState<LigneSaisie[]>([{ ...LIGNE_VIDE }])
  const [erreur, setErreur] = useState<string | null>(null)
  const [enregistrement, setEnregistrement] = useState(false)
  const [fichiers, setFichiers] = useState<File[]>([])
  const [demandeCreee, setDemandeCreee] = useState<{ id: number; reference: string } | null>(null)

  // Préremplissage du formulaire en mode modification.
  /* eslint-disable react-hooks/set-state-in-effect */
  useEffect(() => {
    if (!estModification || !demandeExistante || demandeId) return
    setDemandeId(demandeExistante.id)
    setSocieteId(demandeExistante.societeId ?? null)
    setClientTexte(demandeExistante.nomSociete ?? '')
    setResponsableId(demandeExistante.clientResponsableId ?? null)
    setResponsableTexte(demandeExistante.nomResponsable ?? '')
    setCommercialId(demandeExistante.commercialId ?? '')
    setDateDemande((demandeExistante.dateDemande ?? '').slice(0, 10))
    setCommentaire(demandeExistante.commentaire ?? '')
    const lignesExistantes: LigneSaisie[] = (demandeExistante.lignes ?? []).map((l) => ({
      id: l.id,
      categorie: (l.categorie === 'DEBOURS' ? 'DEBOURS' : 'EXTERNALISATION'),
      serviceId: l.serviceId ?? '',
      domaineId: '',
      tarif: l.tarif != null ? String(l.tarif) : '',
      designationDebours: l.designationDebours ?? '',
      montantDebours: l.montantDebours != null ? String(l.montantDebours) : '',
      typePrestation: l.typePrestation ?? 'PRESTATION',
    }))
    setLignes(lignesExistantes.length ? lignesExistantes : [{ ...LIGNE_VIDE }])
    setLignesInitiales(lignesExistantes)
    setIdsLignesInitiales(lignesExistantes.map((l) => l.id).filter((id): id is number => id !== undefined))
  }, [estModification, demandeExistante, demandeId])

  useEffect(() => {
    const factures = facturesExistantes ?? []
    if (factures.length) {
      setMode((factures[0].modeFacturation ?? 'PAR_SERVICE') as ModeFacturation)
    }
  }, [facturesExistantes])

  useEffect(() => {
    setPiceJointesExistantes(piceJointes ?? [])
  }, [piceJointes])
  /* eslint-enable react-hooks/set-state-in-effect */

  const { data: societes, reload: reloadSocietes } = useApi<ApiPage<Societe>>(
    () => clientsApi.list({ page: 0, size: 100, recherche: null }, {}, { champ: 'nomSociete', sens: 'asc' }),
    [],
  )
  const { data: commerciaux } = useApi<ApiPage<Commercial>>(
    () => commerciauxApi.list({ page: 0, size: 100, recherche: null }, { actif: true }),
    [],
  )
  const { data: pageResponsables, reload: reloadResponsables } = useApi<ApiPage<Responsable>>(
    () => responsablesApi.list({ page: 0, size: 100, recherche: null }, { actif: true }),
    [],
  )
  const { data: pageDomaines, reload: reloadDomaines } = useApi<ApiPage<Domaine>>(
    () => domainesApi.list({ page: 0, size: 100, recherche: null }, {}),
    [],
  )
  const { data: pageServices, reload: reloadServices } = useApi<ApiPage<Service>>(
    () => servicesApi.list({ page: 0, size: 100, recherche: null }, { actif: true }),
    [],
  )

  const nomsServices = useMemo(
    () => new Map((pageServices?.content ?? []).map((s) => [s.id, s.nomService])),
    [pageServices],
  )
  const typesServices = useMemo(
    () => new Map((pageServices?.content ?? []).map((s) => [s.id, s.typeService])),
    [pageServices],
  )
  const descriptionsServices = useMemo(
    () => new Map((pageServices?.content ?? []).map((s) => [s.id, s.description])),
    [pageServices],
  )

  const total = lignes.reduce((somme, l) => somme + (Number(l.tarif) || 0), 0)
  const lignesDebours = lignes.filter((l) => l.categorie === 'DEBOURS')
  const lignesExte = lignes.filter((l) => l.categorie !== 'DEBOURS')

  const optionsClients = useMemo(
    () => [
      ...(societes?.content ?? []).map((s) => ({ id: s.id, label: s.nomSociete })),
      { id: OPTION_CREATION, label: LABEL_CREATION },
    ],
    [societes],
  )

  // Pré-remplit le nom du client quand ?societeId est fourni (ajustement pendant
  // le rendu, pas dans un effet : pas de rendus en cascade).
  const [texteInit, setTexteInit] = useState(false)
  if (!texteInit && (societeId === null || (societes?.content ?? []).length > 0)) {
    setTexteInit(true)
    if (societeId !== null && clientTexte === '') {
      const trouve = (societes?.content ?? []).find((s) => s.id === societeId)
      if (trouve) setClientTexte(trouve.nomSociete)
    }
  }
  const optionsResponsables = useMemo(() => {
    const tous = pageResponsables?.content ?? []
    const filtres =
      societeId !== null
        ? tous.filter((r) => r.societeId === societeId)
        : creationSansSociete
          ? tous.filter((r) => r.societeId === null)
          : tous
    return filtres.map((r) => ({ id: r.id, label: r.nomClient }))
  }, [pageResponsables, societeId, creationSansSociete])

  const [clientModalOpen, setClientModalOpen] = useState(false)
  const [responsableModalOpen, setResponsableModalOpen] = useState(false)
  const [serviceModalLigne, setServiceModalLigne] = useState<number | null>(null)

  const handleSaveService = async (payload: {
    nomService: string
    domaineId?: number | null
    description?: string | null
  }) => {
    const cree = await servicesApi.create({
      nomService: payload.nomService,
      typeService: 'STANDARD',
      description: payload.description ?? null,
      domaineId: payload.domaineId ?? null,
    })
    reloadServices()
    if (serviceModalLigne !== null) {
      setLigne(serviceModalLigne, {
        serviceId: cree.id,
        domaineId: payload.domaineId ? String(payload.domaineId) : '',
      })
    }
    setServiceModalLigne(null)
  }

  const texteClientPropre = clientTexte.trim()
  const correspondanceClientExacte =
    texteClientPropre !== '' &&
    optionsClients.some((o) => o.label.toLowerCase() === texteClientPropre.toLowerCase())
  const texteResponsablePropre = responsableTexte.trim()
  const correspondanceResponsableExacte =
    texteResponsablePropre !== '' &&
    optionsResponsables.some((o) => o.label.toLowerCase() === texteResponsablePropre.toLowerCase())

  const choisirClient = (id: number | string | null) => {
    if (id === OPTION_CREATION) {
      setCreationSansSociete(true)
      setSocieteId(null)
      setClientTexte(LABEL_CREATION)
      setResponsableId(null)
      setResponsableTexte('')
    } else if (typeof id === 'number') {
      const trouve = (societes?.content ?? []).find((s) => s.id === id)
      setSocieteId(id)
      setCreationSansSociete(false)
      setClientTexte(trouve?.nomSociete ?? '')
    } else {
      setSocieteId(null)
      setCreationSansSociete(false)
    }
    setErreur(null)
  }

  const choisirResponsable = (id: number | string | null) => {
    if (typeof id === 'number') {
      const trouve = (pageResponsables?.content ?? []).find((r) => r.id === id)
      setResponsableId(id)
      setResponsableTexte(trouve?.nomClient ?? '')
    } else {
      setResponsableId(null)
    }
    setErreur(null)
  }

  const handleSaveClient = async (payload: CreateSocietePayload & { responsable: string }) => {
    const { responsable, ...societe } = payload
    const cree = await clientsApi.create(societe)
    const responsableCree = await responsablesApi.create({ societeId: cree.id, nomClient: responsable })
    reloadSocietes()
    reloadDomaines()
    reloadResponsables()
    setSocieteId(cree.id)
    setCreationSansSociete(false)
    setClientTexte(cree.nomSociete)
    setResponsableId(responsableCree.id)
    setResponsableTexte(responsableCree.nomClient)
    setClientModalOpen(false)
  }

  const handleResponsableCree = async () => {
    setResponsableModalOpen(false)
    const cherche = responsableTexte.trim()
    try {
      const page = await responsablesApi.list(
        { page: 0, size: 5, recherche: cherche || null },
        { actif: true },
      )
      const trouve = page.content.find(
        (r) => r.nomClient.toLowerCase() === cherche.toLowerCase(),
      )
      if (trouve) {
        setResponsableId(trouve.id)
        setResponsableTexte(trouve.nomClient)
      }
    } catch {
      // La liste sera rechargée ; sélection manuelle sinon.
    }
    reloadResponsables()
  }

  // Services déjà choisis : masqués des autres selects (pas de doublon).
  const selectionnes = useMemo(
    () => new Set(lignes.map((l) => l.serviceId).filter((id): id is number => id !== '')),
    [lignes],
  )
  // const aujourdhui = useMemo(() => new Date().toISOString().slice(0, 10), [])

  const setLigne = (index: number, patch: Partial<LigneSaisie>) => {
    setLignes((liste) => liste.map((l, i) => (i === index ? { ...l, ...patch } : l)))
    setErreur(null)
  }

  const validerEtape = (index: number): string | null => {
    if (index === 0) {
      if (!dateDemande) return 'La date de demande est obligatoire'
      if (societeId === null && !creationSansSociete) {
        if (texteClientPropre === '') return null
        return 'Sélectionnez le client, « Création d’entreprise », ou créez la société'
      }
      if (responsableId === null && texteResponsablePropre !== '') {
        return 'Sélectionnez le responsable ou créez-le'
      }
      return null
    }
    if (lignes.length === 0) return 'Ajoutez au moins une ligne'
    const vus = new Set<number>()
    let typeSolo = false
    for (const [i, l] of lignes.entries()) {
      if (l.categorie === 'DEBOURS') {
        if (!l.designationDebours.trim()) return `Ligne ${i + 1} : désignation du débours obligatoire`
        if (l.montantDebours.trim() !== '' && Number.isNaN(Number(l.montantDebours))) return `Ligne ${i + 1} : le montant du débours doit être un nombre`
        if (l.montantDebours.trim() !== '' && Number(l.montantDebours) < 0) return `Ligne ${i + 1} : le montant du débours doit être positif ou nul`
        continue
      }
      if (l.serviceId === '') return `Ligne ${i + 1} : service obligatoire`
      if (vus.has(l.serviceId)) return 'Un service ne peut pas être sélectionné deux fois'
      vus.add(l.serviceId)
      if (!l.tarif || Number(l.tarif) < 0 || Number.isNaN(Number(l.tarif))) {
        return `Ligne ${i + 1} : tarif positif ou nul obligatoire`
      }
      if (estTypeServiceSolo(typesServices.get(l.serviceId))) typeSolo = true
    }
    if (typeSolo && lignes.length > 1) {
      return "Un service de création d'entreprise ou de transaction immobilière ne peut pas être combiné avec d'autres services"
    }
    return null
  }

  const telechargerRecapitulatif = async () => {
    if (!demandeId) return
    try {
      const { data } = await http.get<Blob>(
        `/demandes/${demandeId}/documents/recapitulatif`,
        { responseType: 'blob' },
      )
      telechargerBlob(data, `recapitulatif-${referenceEdit}.pdf`)
    } catch {
      setErreur('Téléchargement du récapitulatif impossible.')
    }
  }

  const handleTerminer = async () => {
    setEnregistrement(true)
    setErreur(null)
    try {
      if (estModification) {
        if (!demandeId) {
          setErreur('Impossible de charger la demande à modifier.')
          return
        }
        await demandesApi.update(demandeId, {
          clientResponsableId: responsableId,
          commercialId: commercialId === '' ? null : commercialId,
          dateDemande,
          modeFacturation: mode,
          commentaire: commentaire.trim() || null,
        })

        const construirePayload = (l: LigneSaisie) => l.categorie === 'DEBOURS'
          ? {
              serviceId: null,
              tarif: null,
              categorie: 'DEBOURS' as const,
              designationDebours: l.designationDebours.trim(),
              montantDebours: l.montantDebours.trim() !== '' ? Number(l.montantDebours) : null,
              typePrestation: null,
            }
          : {
              serviceId: l.serviceId as number,
              tarif: Number(l.tarif),
              categorie: 'EXTERNALISATION' as const,
              designationDebours: null,
              montantDebours: null,
              typePrestation: l.typePrestation || 'PRESTATION',
            }

        const idsFinaux = lignes.map((l) => l.id).filter((id): id is number => id !== undefined)
        for (const idInitial of idsLignesInitiales) {
          if (!idsFinaux.includes(idInitial)) {
            await lignesApi.remove(demandeId, idInitial)
          }
        }
        for (const l of lignes) {
          const initial = l.id ? lignesInitiales.find((x) => x.id === l.id) : undefined
          const structureModifiee = !initial
            || initial.categorie !== l.categorie
            || initial.serviceId !== l.serviceId
            || initial.montantDebours !== l.montantDebours
          if (l.id && !structureModifiee) {
            await lignesApi.update(demandeId, l.id, {
              tarif: l.categorie === 'DEBOURS' ? null : Number(l.tarif),
              designationDebours: l.categorie === 'DEBOURS' ? l.designationDebours.trim() : null,
              typePrestation: l.categorie === 'DEBOURS' ? null : (l.typePrestation || 'PRESTATION'),
            })
          } else {
            if (l.id) await lignesApi.remove(demandeId, l.id)
            await lignesApi.create(demandeId, construirePayload(l))
          }
        }
        for (const id of pjSupprimees) {
          await documentsApi.remove(id)
        }
        for (const fichier of fichiers) {
          await documentsApi.uploadDemande(demandeId, fichier, null)
        }
        navigate(`/demandes/${referenceEdit}`)
        return
      }

      let cible = demandeCreee
      if (!cible) {
        const payloadLignes = lignes.map((l) =>
          l.categorie === 'DEBOURS'
            ? {
                serviceId: null,
                tarif: null,
                categorie: 'DEBOURS' as const,
                designationDebours: l.designationDebours.trim(),
                montantDebours: l.montantDebours.trim() !== '' ? Number(l.montantDebours) : null,
              }
            : {
                serviceId: l.serviceId as number,
                tarif: Number(l.tarif),
                categorie: 'EXTERNALISATION' as const,
                designationDebours: null,
                // Tous les services acceptent PRESTATION / ABONNEMENT_MENSUEL
                typePrestation: l.typePrestation || 'PRESTATION',
              },
        )
        const creee = await demandesApi.create({
          societeId,
          clientResponsableId: responsableId,
          commercialId: commercialId === '' ? null : commercialId,
          dateDemande,
          commentaire: commentaire.trim() || null,
          lignes: payloadLignes,
          modeFacturation: mode,
        })
        cible = { id: creee.id, reference: creee.referenceDemande }
        setDemandeCreee(cible)
      }
      for (const fichier of fichiers) {
        await documentsApi.uploadDemande(cible.id, fichier, null)
      }
      const typeSolo = lignes
        .map((l) => typesServices.get(l.serviceId as number))
        .find(estTypeServiceSolo)
      navigate(
        typeSolo === 'CREATION'
          ? `/demandes/${cible.reference}?onglet=dossier`
          : typeSolo === 'TRANSACTION_IMMOBILIERE'
            ? `/demandes/${cible.reference}?onglet=dossier-transaction`
            : `/demandes/${cible.reference}`,
      )
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Échec de l’enregistrement'
      setErreur(
        demandeCreee
          ? `La demande ${demandeCreee.reference} a été créée, mais l'envoi des pièces jointes a échoué : ${message}`
          : message,
      )
    } finally {
      setEnregistrement(false)
    }
  }

  const commercialLabel =
    (commerciaux?.content ?? []).find((c) => c.id === commercialId)?.nomCommercial ?? ''

  const descriptionsLignes = lignes.flatMap((ligne, index) => {
    if (ligne.categorie === 'DEBOURS' || ligne.serviceId === '') return []
    const description = descriptionsServices.get(ligne.serviceId as number)
    if (!description || !descriptionEnTexte(description)) return []
    return [{
      label: nomsServices.get(ligne.serviceId as number) ?? `Service ${index + 1}`,
      valeur: <RichTextView html={description} />,
    }]
  })

  const recapSections: SectionRecapitulatif[] = [
    {
      titre: 'Demande',
      lignes: [
        { label: 'Client', valeur: clientTexte },
        { label: 'Responsable', valeur: responsableTexte },
        { label: 'Commercial', valeur: commercialLabel },
        { label: 'Date', valeur: dateDemande ? formatDate(dateDemande) : '' },
        {
          label: 'Facturation',
          valeur: mode === 'PAR_SERVICE' ? 'Une facture par service' : 'Facture unique',
        },
        {
          label: 'Référence',
          valeur: demandeCreee?.reference ?? '— (générée à l’enregistrement)',
        },
        {
          label: 'Pièces jointes',
          valeur:
            fichiers.length === 0
              ? ''
              : `${fichiers.length} fichier${fichiers.length > 1 ? 's' : ''}`,
        },
      ],
    },
    {
      titre: 'Lignes',
      lignes: [
        ...lignes.map((ligne, index) => {
          if (ligne.categorie === 'DEBOURS') {
            return {
              label: `Débours ${index + 1} : ${ligne.designationDebours.trim() || '—'}`,
              valeur: 'Montant à « Valider » sur la ligne',
            }
          }
          const nom =
            ligne.serviceId !== ''
              ? nomsServices.get(ligne.serviceId as number)
              : undefined
          const tarif =
            ligne.tarif !== '' && !Number.isNaN(Number(ligne.tarif))
              ? formatMontantMGA(Number(ligne.tarif))
              : ''
          return {
            label: nom ?? `Service ${index + 1}`,
            valeur: tarif,
          }
        }),
        { label: 'Montant total (hors débours non validés)', valeur: formatMontantMGA(total) },
        { label: 'Débours', valeur: `${lignesDebours.length} ligne${lignesDebours.length > 1 ? 's' : ''}${lignesExte.length > 0 ? ` / ${lignesExte.length} service${lignesExte.length > 1 ? 's' : ''}` : ''}` },
      ],
    },
    ...(descriptionsLignes.length > 0
      ? [{ titre: 'Descriptions des services', lignes: descriptionsLignes }]
      : []),
  ]

  return (
    <div className="app-page responsables-page">
      <header className="page-header page-header-sticky">
        <div>
          <h1>{estModification ? 'Modifier la demande de service' : 'Nouvelle demande de service'}</h1>
          <p>
            {estModification
              ? 'Modifiez les informations puis enregistrez ; les changements sont tracés dans l’historique et le journal d’audit.'
              : 'Le statut initial de la demande est « En attente » ; la facture proforma est générée à la création.'}
          </p>
        </div>
        {estModification && (
          <button type="button" className="btn-ghost" onClick={() => void telechargerRecapitulatif()}>
            Récapitulatif PDF
          </button>
        )}
      </header>

      <div className="split-layout">
        <section className="card card-pad">
          <FormEtapes
            etapes={[
              { titre: 'Demande', description: 'Client, responsable, commercial et facturation.' },
              { titre: 'Services', description: 'Un ou plusieurs services, chacun avec tarif.' },
            ]}
            validerEtape={validerEtape}
            onTerminer={() => void handleTerminer()}
            onAnnuler={() => navigate('/demandes')}
            enregistrement={enregistrement}
            erreur={erreur}
            libelleTerminer={estModification ? 'Enregistrer les modifications' : 'Créer la demande'}
          >
            {(etape) =>
              etape === 0 ? (
                <div className="form-grid form-grid--2">
                <div className="field">
                  <span className="field-label">Client (société)</span>
                  <Autocomplete
                    value={clientTexte}
                    placeholder="Rechercher une société…"
                    onTextChange={(texte) => {
                      setClientTexte(texte)
                      setSocieteId(null)
                      setCreationSansSociete(false)
                      setErreur(null)
                    }}
                    onPick={(option) => choisirClient(option ? option.id : null)}
                    options={optionsClients}
                    footer={
                      texteClientPropre !== '' && !correspondanceClientExacte ? (
                        <button
                          type="button"
                          className="btn-link"
                          onClick={() => setClientModalOpen(true)}
                        >
                          Créer « {texteClientPropre} » comme nouvelle société
                        </button>
                      ) : undefined
                    }
                  />
                </div>

                <div className="field">
                  <span className="field-label">Responsable</span>
                  <Autocomplete
                    value={responsableTexte}
                    placeholder={
                      societeId !== null
                        ? 'Rechercher un responsable…'
                        : 'Rechercher ou créer un responsable…'
                    }
                    onTextChange={(texte) => {
                      setResponsableTexte(texte)
                      setResponsableId(null)
                      setErreur(null)
                    }}
                    onPick={(option) => choisirResponsable(option ? option.id : null)}
                    options={optionsResponsables}
                    footer={
                      texteResponsablePropre !== '' && !correspondanceResponsableExacte ? (
                        <button
                          type="button"
                          className="btn-link"
                          onClick={() => setResponsableModalOpen(true)}
                        >
                          Créer « {texteResponsablePropre} » comme nouveau responsable
                        </button>
                      ) : undefined
                    }
                  />
                </div>

                  <label className="field">
                    Commercial
                    <select
                      value={commercialId}
                      onChange={(e) => {
                        setCommercialId(e.target.value ? Number(e.target.value) : '')
                        setErreur(null)
                      }}
                    >
                      <option value="">— Aucun —</option>
                      {(commerciaux?.content ?? []).map((c) => (
                        <option key={c.id} value={c.id}>
                          {c.nomCommercial}
                        </option>
                      ))}
                    </select>
                  </label>

                  <label className="field">
                    Date de demande
                    <input
                      type="date"
                      value={dateDemande}
                      onChange={(e) => setDateDemande(e.target.value)}
                    />
                  </label>

                  <div className="field form-grid__full">
                    <span className="field-label">Mode de facturation</span>
                    <div style={{ display: 'flex', gap: 16 }}>
                      <label style={{ display: 'flex', gap: 6, alignItems: 'center' }}>
                        <input
                          type="radio"
                          name="mode"
                          checked={mode === 'PAR_SERVICE'}
                          onChange={() => setMode('PAR_SERVICE')}
                        />
                        Une facture par service
                      </label>
                      <label style={{ display: 'flex', gap: 6, alignItems: 'center' }}>
                        <input
                          type="radio"
                          name="mode"
                          checked={mode === 'UNIQUE'}
                          onChange={() => setMode('UNIQUE')}
                        />
                        Facture unique
                      </label>
                    </div>
                  </div>

                  <label className="field form-grid__full">
                    Commentaire
                    <textarea
                      value={commentaire}
                      onChange={(e) => setCommentaire(e.target.value)}
                      placeholder="Précisions éventuelles"
                      rows={3}
                      style={{ height: 92, minHeight: 92 }}
                    />
                  </label>

                  {estModification && piceJointesExistantes.length > 0 && (
                    <div className="field">
                      <span className="field-label">Pièces jointes existantes</span>
                      {piceJointesExistantes.filter((p) => !pjSupprimees.includes(p.id)).map((p) => (
                        <div key={p.id} style={{ display: 'flex', justifyContent: 'space-between', gap: 8, padding: '4px 0' }}>
                          <span>{p.nomOriginal}</span>
                          <button
                            type="button"
                            className="btn-link"
                            onClick={() => setPjSupprimees((ids) => [...ids, p.id])}
                          >
                            Retirer
                          </button>
                        </div>
                      ))}
                    </div>
                  )}

                  <SelectionFichiers
                    fichiers={fichiers}
                    onChange={setFichiers}
                    desactive={enregistrement}
                  />
                </div>
              ) : (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                  {lignes.map((l, i) => (
                    <div key={i} className="card card-pad" style={{ background: 'var(--c-bg)' }}>
                      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                        <strong>{l.categorie === 'DEBOURS' ? `Débours ${i + 1}` : `Service ${i + 1}`}</strong>
                        {lignes.length > 1 && (
                          <button
                            type="button"
                            className="btn-ghost"
                            onClick={() => setLignes((liste) => liste.filter((_, j) => j !== i))}
                          >
                            Retirer
                          </button>
                        )}
                      </div>
                      <div className="form-grid form-grid--2" style={{ marginTop: 8 }}>
                        <label className="field form-grid__full">
                          Catégorie <span className="required">*</span>
                          <select
                            value={l.categorie}
                            onChange={(e) => setLigne(i, { categorie: e.target.value as 'EXTERNALISATION' | 'DEBOURS' })}
                          >
                            <option value="EXTERNALISATION">Externalisation (service catalogue)</option>
                            <option value="DEBOURS">Débours (désignation + montant à valider)</option>
                          </select>
                          <span className="form-help">
                            {l.categorie === 'DEBOURS'
                              ? 'Statut initial « En attente », puis « Non payé » à la validation du montant.'
                              : 'Service du catalogue avec tarif.'}
                          </span>
                        </label>
                        {l.categorie === 'DEBOURS' ? (
                          <>
                            <label className="field form-grid__full">
                              Désignation du débours <span className="required">*</span>
                              <input
                                value={l.designationDebours}
                                onChange={(e) => setLigne(i, { designationDebours: e.target.value })}
                                placeholder="Ex. Déplacement, timbres, divers…"
                                maxLength={255}
                              />
                            </label>
                            <label className="field form-grid__full">
                              Montant du débours (MGA) — facultatif
                              <input
                                type="number"
                                min={0}
                                step="1"
                                value={l.montantDebours}
                                onChange={(e) => setLigne(i, { montantDebours: e.target.value })}
                                placeholder="Ex. 150000 — laisser vide pour valider ensuite"
                              />
                              <span className="form-help">
                                Facultatif — s&apos;il est renseigné, le débours est directement validé (aucun « Valider le montant » à faire ensuite).
                              </span>
                            </label>
                          </>
                        ) : (
                        <>

                        {/* Service (colonne gauche) */}
                        {/* Domaine + Service (côte à côte) */}
                        <label className="field">
                          Domaine
                          <select
                            value={l.domaineId}
                            onChange={(e) => {
                              const val = e.target.value
                              setLigne(i, { domaineId: val })
                              if (val === '') {
                                setLigne(i, { serviceId: '' })
                              }
                            }}
                          >
                            <option value="">Tous les domaines</option>
                            {(pageDomaines?.content ?? []).map((d) => (
                              <option key={d.id} value={String(d.id)}>
                                {d.nomDomaine}
                              </option>
                            ))}
                          </select>
                        </label>

                        <label className="field">
                          Service 
                          {/* <span className="required">*</span> */}
                          <select
                            value={l.serviceId}
                            onChange={(e) => {
                              if (e.target.value === OPTION_SERVICE_AUTRE) {
                                setServiceModalLigne(i)
                                return
                              }
                              setLigne(i, {
                                serviceId: e.target.value ? Number(e.target.value) : '',
                              })
                            }}
                          >
                            <option value="">— Choisir —</option>
                            {(pageServices?.content ?? [])
                              .filter(
                                (s) =>
                                  (l.domaineId === '' || s.domaineId === Number(l.domaineId)) &&
                                  (s.id === l.serviceId || !selectionnes.has(s.id)),
                              )
                              .map((s) => (
                                <option key={s.id} value={s.id}>
                                  {s.nomService}
                                </option>
                              ))}
                            <option value={OPTION_SERVICE_AUTRE}>Autre (créer un service)</option>
                          </select>
                        </label>

                        

                        {/* Tous les services (STANDARD, CREATION, TRANSACTION) acceptent les deux valeurs */}
                        <label className="field">
                          Type de prestation <span className="required">*</span>
                          <select
                            value={l.typePrestation}
                            onChange={(e) => setLigne(i, { typePrestation: e.target.value })}
                          >
                            <option value="PRESTATION">Prestation</option>
                            <option value="ABONNEMENT_MENSUEL">Abonnement mensuel</option>
                          </select>
                        </label>
                        <label className="field">
                          Tarif (MGA) <span className="required">*</span>
                          <input
                            type="number"
                            min={0}
                            value={l.tarif}
                            onChange={(e) => setLigne(i, { tarif: e.target.value })}
                            placeholder="Ex. 2000000"
                          />
                        </label>

                        </>
                        )}
                      </div>
                    </div>
                  ))}
                  <button
                    type="button"
                    className="btn-ghost"
                    style={{ alignSelf: 'flex-start' }}
                    onClick={() => setLignes((liste) => [...liste, { ...LIGNE_VIDE }])}
                  >
                    + Ajouter une ligne
                  </button>
                </div>
              )
            }
          </FormEtapes>
        </section>

        <RecapitulatifForm
          sections={recapSections}
          note={
            <>
              <strong>Montants figés</strong> : les factures proforma sont générées à la
              création ; les échéances, paiements et rapports s&apos;appuient sur ces montants.
            </>
          }
        />
      </div>

      <ClientFormModal
        open={clientModalOpen}
        client={null}
        onClose={() => setClientModalOpen(false)}
        onSave={handleSaveClient}
      />

      <ResponsableFormModal
        open={responsableModalOpen}
        responsable={null}
        societeDefaut={
          societeId !== null
            ? {
                id: societeId,
                nom:
                  (societes?.content ?? []).find((s) => s.id === societeId)?.nomSociete ?? '',
              }
            : null
        }
        onClose={() => setResponsableModalOpen(false)}
        onSaved={() => void handleResponsableCree()}
      />

      <ServiceFormModal
        open={serviceModalLigne !== null}
        service={null}
        domaines={pageDomaines?.content ?? []}
        onClose={() => setServiceModalLigne(null)}
        onSave={(payload) =>
          handleSaveService({
            nomService: payload.nomService,
            domaineId: payload.domaineId,
            description: payload.description,
          })
        }
      />
    </div>
  )
}
