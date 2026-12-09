import { nettoyerHtmlDescription } from '@/utils/htmlDescription'

/** Affiche une description mise en forme, après nettoyage systématique du HTML. */
export function RichTextView({
  html,
  className = '',
}: {
  html: string | null | undefined
  className?: string
}) {
  const contenu = nettoyerHtmlDescription(html)
  if (!contenu) return <>—</>
  return (
    <div
      className={`rte-view ${className}`.trim()}
      dangerouslySetInnerHTML={{ __html: contenu }}
    />
  )
}
