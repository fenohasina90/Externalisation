import { useState } from 'react'
import { useApi } from '@/hooks/useApi'
import type { ApiPage } from '@/types'
import { contactsPersonnelApi } from '../services/administration.service'
import type { ContactPersonnel } from '../types'

export type ContactPersonnelFilter = 'tous' | 'actifs' | 'inactifs'

/** Liste paginée des contacts du personnel du cabinet. */
export function useContactsPersonnelList(size = 8) {
  const [page, setPage] = useState(0)
  const [filtre, setFiltre] = useState<ContactPersonnelFilter>('tous')
  const [recherche, setRecherche] = useState('')

  const actif = filtre === 'tous' ? undefined : filtre === 'actifs'

  const { data, loading, error, reload } = useApi<ApiPage<ContactPersonnel>>(
    () => contactsPersonnelApi.list(
      { page, size, recherche: recherche.trim() || null },
      { actif },
    ),
    [page, size, filtre, recherche],
  )

  return {
    items: data?.content ?? [],
    total: data?.totalElements ?? 0,
    totalPages: data?.totalPages ?? 0,
    page,
    size,
    loading,
    error,
    reload,
    setPage,
    filtre,
    setFiltre: (value: ContactPersonnelFilter) => {
      setFiltre(value)
      setPage(0)
    },
    recherche,
    setRecherche: (value: string) => {
      setRecherche(value)
      setPage(0)
    },
  }
}
