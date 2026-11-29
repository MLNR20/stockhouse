import type { Conversion } from '../schemas/conversion.ts'
import type { Product } from '../schemas/product.ts'
import type { UnitOfMeasure } from '../schemas/unitOfMeasure.ts'
import { formatMoney } from '../utils/format.ts'
import { newProductRow, rowAmount, type ProductRow, type ProductRowErrors } from '../utils/productRows.ts'
import ComboBox from './ComboBox.tsx'

type Props = {
  rows: ProductRow[]
  onChange: (rows: ProductRow[]) => void
  products: Product[]
  units: UnitOfMeasure[]
  /** Used to turn "2 Case" into base units for the price. */
  conversions: Conversion[]
  errors?: Record<number, ProductRowErrors>
  /** Which products the dropdown offers (default: all), e.g. only those the chosen supplier supplies. */
  isOffered?: (productId: string) => boolean
  /** Shown under a row whose product is no longer offered. */
  notOfferedMessage?: string
  /** The unit a product is usually sold in, filled into "Sold as" when the product is picked. */
  usualUnitOf?: (productId: string) => string | null | undefined
}

const inputClass =
  'w-full rounded-md border bg-white px-3 py-2 text-sm outline-none focus:ring-1 border-slate-300 focus:border-blue-500 focus:ring-blue-500'

const COLUMNS = 'sm:grid-cols-[2fr_1.2fr_0.8fr_1fr_2.25rem]'

/**
 * An editor for several products at once: one row each (product, unit, quantity), an "Add row" button, and each
 * row's price at the product's base price with a total, recalculated as you type. Picking a product fills in its
 * usual unit, which can be changed. The parent owns the rows; see utils/productRows.ts for creating and checking
 * them.
 */
export default function ProductRows({
  rows,
  onChange,
  products,
  units,
  conversions,
  errors = {},
  isOffered = () => true,
  notOfferedMessage = 'This product is not available here',
  usualUnitOf = () => null,
}: Props) {
  const productById = new Map(products.map((p) => [p.id, p]))
  const unitOptions = units.map((u) => ({ value: u.id, label: u.name }))
  const offered = products.filter((p) => isOffered(p.id)).map((p) => ({ value: p.id, label: p.name }))

  const update = (key: number, patch: Partial<ProductRow>) =>
    onChange(rows.map((r) => (r.key === key ? { ...r, ...patch } : r)))

  /** Another product brings its own usual unit. A unit chosen before any product is kept if it has none. */
  const pickProduct = (row: ProductRow, productId: string) => {
    const usual = usualUnitOf(productId)
    const known = units.find((u) => u.id === usual)?.id // a deleted unit is not filled in
    update(row.key, { productId, howSoldId: known ?? (row.productId ? '' : row.howSoldId) })
  }

  const priced = rows.map((row) => rowAmount(row, productById.get(row.productId)?.basePrice, conversions))
  const total = priced.reduce((sum, p) => sum + (p?.amount ?? 0), 0)

  return (
    <div className="space-y-3">
      <div className={`hidden gap-3 text-sm font-medium text-slate-700 sm:grid ${COLUMNS}`} aria-hidden="true">
        <span>Product</span>
        <span>Sold as</span>
        <span>Quantity</span>
        <span className="text-right">Price</span>
        <span />
      </div>

      {rows.map((row, index) => {
        const product = productById.get(row.productId)
        const price = priced[index]
        const unavailable = product !== undefined && !isOffered(product.id)
        const productError = errors[row.key]?.productId ?? (unavailable ? notOfferedMessage : undefined)
        const quantityError = errors[row.key]?.quantity
        // The row still names a product that is no longer offered, without listing it.
        const options = unavailable ? [...offered, { value: product.id, label: product.name, hidden: true }] : offered
        const label = 'mb-1 block text-sm font-medium text-slate-700 sm:sr-only'

        return (
          <div key={row.key} className={`grid gap-3 sm:items-start ${COLUMNS}`}>
            <div>
              <label htmlFor={`pr-product-${row.key}`} className={label}>
                Product
              </label>
              <ComboBox
                id={`pr-product-${row.key}`}
                value={row.productId}
                options={options}
                onChange={(productId) => pickProduct(row, productId)}
                placeholder="Type or select a product"
                aria-invalid={productError ? true : undefined}
                className={inputClass}
              />
              {productError && <p className="mt-1 text-xs text-red-600">{productError}</p>}
            </div>

            <div>
              <label htmlFor={`pr-unit-${row.key}`} className={label}>
                Sold as
              </label>
              <ComboBox
                id={`pr-unit-${row.key}`}
                value={row.howSoldId}
                options={unitOptions}
                onChange={(howSoldId) => update(row.key, { howSoldId })}
                placeholder="Base units"
                className={inputClass}
              />
            </div>

            <div>
              <label htmlFor={`pr-quantity-${row.key}`} className={label}>
                Quantity
              </label>
              <input
                id={`pr-quantity-${row.key}`}
                type="number"
                min={1}
                value={row.quantity}
                onChange={(e) => update(row.key, { quantity: e.target.value })}
                aria-invalid={quantityError ? true : undefined}
                className={inputClass}
              />
              {quantityError && <p className="mt-1 text-xs text-red-600">{quantityError}</p>}
            </div>

            <div className="text-sm sm:pt-2 sm:text-right">
              <span className="font-semibold text-slate-900">{price ? formatMoney(price.amount) : '—'}</span>
              {price && product && (
                <span className="block text-xs text-slate-400">
                  {price.baseUnits.toLocaleString()} × {formatMoney(product.basePrice)}
                </span>
              )}
            </div>

            <div>
              {rows.length > 1 && (
                <button
                  type="button"
                  onClick={() => onChange(rows.filter((r) => r.key !== row.key))}
                  aria-label={`Remove row ${index + 1}`}
                  title="Remove this row"
                  className="flex h-[2.25rem] w-[2.25rem] items-center justify-center rounded-md text-slate-400 hover:bg-red-50 hover:text-red-600"
                >
                  <svg
                    className="h-4 w-4"
                    fill="none"
                    viewBox="0 0 24 24"
                    stroke="currentColor"
                    strokeWidth={2}
                    strokeLinecap="round"
                    aria-hidden="true"
                  >
                    <path d="M6 6l12 12M6 18L18 6" />
                  </svg>
                </button>
              )}
            </div>
          </div>
        )
      })}

      <div className="flex flex-wrap items-center justify-between gap-3">
        <button
          type="button"
          onClick={() => onChange([...rows, newProductRow()])}
          className="rounded-md border border-slate-300 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-100"
        >
          + Add row
        </button>
        <p className="text-sm text-slate-600" aria-live="polite">
          Estimated total: <span className="text-base font-semibold text-slate-900">{formatMoney(total)}</span>
          <span className="ml-1.5 text-xs text-slate-400">at base prices</span>
        </p>
      </div>
    </div>
  )
}
