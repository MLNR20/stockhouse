import { useMemo, useState } from 'react'
import { api } from '../api.ts'
import type { FieldConfig } from '../components/EntityFormModal.tsx'
import ProductRows from '../components/ProductRows.tsx'
import RecordFormPage from '../components/RecordFormPage.tsx'
import { useCrud } from '../hooks/useCrud.ts'
import { conversionSchema, type Conversion } from '../schemas/conversion.ts'
import { inventorySchema, type Inventory } from '../schemas/inventory.ts'
import { productSchema, type Product } from '../schemas/product.ts'
import {
  NEW_REORDER_STATUSES,
  reorderBatchSchema,
  reorderSchema,
  type ReorderBatch,
  type ReorderBatchValues,
} from '../schemas/reorder.ts'
import { supplierSchema, type Supplier } from '../schemas/supplier.ts'
import { unitOfMeasureSchema, type UnitOfMeasure } from '../schemas/unitOfMeasure.ts'
import { apiErrorMessage } from '../utils/apiError.ts'
import { titleCase } from '../utils/format.ts'
import {
  checkProductRows,
  isBlankRow,
  newProductRow,
  type ProductRow,
  type ProductRowErrors,
} from '../utils/productRows.ts'

const emptyValues: ReorderBatchValues = { supplierId: '', expectedDate: '', status: 'DRAFT' }

const statusOptions = NEW_REORDER_STATUSES.map((status) => ({ value: status, label: titleCase(status) }))

const NOT_SUPPLIED = 'This supplier does not supply this product'

/**
 * Order several products from one supplier at once. Each row becomes its own reorder, so each can be received
 * separately.
 */
export default function ReorderNew() {
  // Only used to offer choices and show prices, so a failure here just leaves the dropdowns empty.
  const { items: suppliers } = useCrud<Supplier>('/api/suppliers', { schema: supplierSchema })
  const { items: products } = useCrud<Product>('/api/products', { schema: productSchema })
  const { items: units } = useCrud<UnitOfMeasure>('/api/how-sold', { schema: unitOfMeasureSchema })
  const { items: conversions } = useCrud<Conversion>('/api/how-sold-conversions', { schema: conversionSchema })
  // Each product's inventory record says which unit it is sold in.
  const { items: inventory } = useCrud<Inventory>('/api/inventory', { schema: inventorySchema })

  const [rows, setRows] = useState<ProductRow[]>(() => [newProductRow()])
  const [rowErrors, setRowErrors] = useState<Record<number, ProductRowErrors>>({})

  const fields = useMemo<FieldConfig<ReorderBatchValues>[]>(
    () => [
      {
        name: 'supplierId',
        label: 'Supplier',
        type: 'select',
        placeholder: 'Select a supplier',
        options: suppliers.map((s) => ({ value: s.id, label: s.supplierName })),
      },
      { name: 'expectedDate', label: 'Expected delivery date (optional)', type: 'date' },
      { name: 'status', label: 'Status', type: 'select', placeholder: 'Select a status', options: statusOptions },
    ],
    [suppliers],
  )

  /** Whether the supplier supplies a product. Before a supplier is chosen, anything may be picked. */
  const suppliedBy = (supplierId: string) => {
    const supplier = suppliers.find((s) => s.id === supplierId)
    return (productId: string) => !supplier || supplier.productIds.includes(productId)
  }

  const count = rows.filter((r) => !isBlankRow(r)).length

  /** Saves a reorder per row. Rows already saved are removed, so trying again does not order them twice. */
  async function create(batch: ReorderBatch) {
    const supplied = suppliedBy(batch.supplierId)
    const { items, errors } = checkProductRows(rows, (id) => (supplied(id) ? null : NOT_SUPPLIED))
    setRowErrors(errors)
    if (Object.keys(errors).length > 0) throw new Error('Check the product rows above.')

    const created: string[] = []
    try {
      for (const { productId, howSoldId, quantity } of items) {
        const { data } = await api.post('/api/reorders', { ...batch, productId, howSoldId, quantity })
        created.push(reorderSchema.parse(data).id)
      }
    } catch (err) {
      if (created.length === 0) throw err
      const saved = new Set(items.slice(0, created.length).map((item) => item.key))
      setRows((all) => all.filter((r) => !saved.has(r.key)))
      throw new Error(`Created ${created.length} of ${items.length} reorders. ${apiErrorMessage(err)}`)
    }
    // One reorder opens its own page; several are found on the list.
    return created.length === 1 ? created[0] : ''
  }

  return (
    <RecordFormPage<ReorderBatchValues, ReorderBatch>
      backTo="/reorders"
      backLabel="Back to reorders"
      title="New reorder"
      subtitle="Ask a supplier for more stock. Add a row for each product; each row is saved as its own reorder."
      permission="reorders:create"
      fields={fields}
      schema={reorderBatchSchema}
      emptyValues={emptyValues}
      submitLabel={count > 1 ? `Create ${count} reorders` : 'Create reorder'}
      create={create}
      openCreated={(id) => `/reorders/${id}`}
      footer={(values) => (
        <>
          <hr className="mb-4 border-slate-200" />
          <ProductRows
            rows={rows}
            onChange={(next) => {
              setRows(next)
              setRowErrors({})
            }}
            products={products}
            units={units}
            conversions={conversions}
            errors={rowErrors}
            isOffered={suppliedBy(values.supplierId)}
            notOfferedMessage={NOT_SUPPLIED}
            usualUnitOf={(productId) => inventory.find((i) => i.productId === productId)?.howSoldId}
          />
        </>
      )}
    />
  )
}
