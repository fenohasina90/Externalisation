import { useEffect, useRef } from 'react'
import {
  nettoyerHtmlDescription,
  normaliserHtmlDescription,
  POLICES_DESCRIPTION,
} from '@/utils/htmlDescription'

interface Props {
  value: string
  onChange: (html: string) => void
  placeholder?: string
  id?: string
}

/** Éditeur WYSIWYG léger : la valeur reste du HTML simple et nettoyé. */
export function RichTextEditor({ value, onChange, placeholder = 'Décrivez le service', id }: Props) {
  const editeur = useRef<HTMLDivElement>(null)
  const dernierHtml = useRef('')
  const selection = useRef<Range | null>(null)

  const memoriserSelection = () => {
    const sel = window.getSelection()
    if (sel && sel.rangeCount && editeur.current?.contains(sel.anchorNode)) {
      selection.current = sel.getRangeAt(0).cloneRange()
    }
  }

  const restaurerSelection = () => {
    const sel = window.getSelection()
    if (selection.current && sel) {
      sel.removeAllRanges()
      sel.addRange(selection.current)
    }
  }

  useEffect(() => {
    const element = editeur.current
    if (!element || value === dernierHtml.current) return
    dernierHtml.current = value
    element.innerHTML = nettoyerHtmlDescription(value)
  }, [value])

  const emettre = () => {
    memoriserSelection()
    const html = normaliserHtmlDescription(editeur.current?.innerHTML ?? '')
    dernierHtml.current = html
    onChange(html)
  }

  const executer = (commande: string, valeur?: string) => {
    editeur.current?.focus()
    restaurerSelection()
    document.execCommand(commande, false, valeur)
    memoriserSelection()
    emettre()
  }

  const bouton = (libelle: string, commande: string, titre: string, gras = false) => (
    <button
      type="button"
      className="rte-outil"
      title={titre}
      aria-label={titre}
      style={gras ? { fontWeight: 800 } : undefined}
      onMouseDown={(e) => e.preventDefault()}
      onClick={() => executer(commande)}
    >
      {libelle}
    </button>
  )

  return (
    <div className="rte">
      <div className="rte-toolbar" role="toolbar" aria-label="Mise en forme de la description">
        {bouton('B', 'bold', 'Gras', true)}
        {bouton('I', 'italic', 'Italique')}
        {bouton('U', 'underline', 'Souligné')}
        {bouton('¶', 'insertLineBreak', 'Saut à la ligne')}
        {bouton('•', 'insertUnorderedList', 'Liste à puces')}
        <select
          className="rte-police"
          aria-label="Police de caractères"
          defaultValue=""
          onMouseDown={(e) => {
            e.stopPropagation()
            memoriserSelection()
          }}
          onChange={(e) => {
            if (e.target.value) executer('fontName', e.target.value)
            e.target.value = ''
          }}
        >
          <option value="">Police</option>
          {POLICES_DESCRIPTION.map((police) => (
            <option key={police} value={police}>{police}</option>
          ))}
        </select>
        {bouton('✕', 'removeFormat', 'Effacer la mise en forme')}
      </div>
      <div
        id={id}
        ref={editeur}
        className="rte-editor"
        contentEditable
        role="textbox"
        aria-multiline="true"
        suppressContentEditableWarning
        data-placeholder={placeholder}
        onInput={emettre}
        onMouseUp={memoriserSelection}
        onKeyUp={memoriserSelection}
        onBlur={emettre}
        onPaste={(e) => {
          e.preventDefault()
          document.execCommand('insertText', false, e.clipboardData.getData('text/plain'))
          emettre()
        }}
      />
    </div>
  )
}
