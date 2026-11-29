import CrudPage from '../components/CrudPage.tsx'
import type { Column } from '../components/DataTable.tsx'
import type { FieldConfig } from '../components/EntityFormModal.tsx'
import {
  UNIT_LEVELS,
  unitOfMeasureInputSchema,
  unitOfMeasureSchema,
  type UnitOfMeasure,
  type UnitOfMeasureFormValues,
  type UnitOfMeasureInput,
} from '../schemas/unitOfMeasure.ts'

const columns: Column<UnitOfMeasure>[] = [
  { key: 'name', header: 'Name' },
  { key: 'level', header: 'Level' },
]

const fields: FieldConfig<UnitOfMeasureFormValues>[] = [
  { name: 'name', label: 'Name' },
  {
    name: 'level',
    label: 'Level (1 is the highest, 5 the lowest)',
    type: 'select',
    placeholder: 'Select a level',
    options: UNIT_LEVELS.map((level) => ({ value: level, label: level })),
  },
]

const emptyValues: UnitOfMeasureFormValues = { name: '', level: '' }

export default function UnitsOfMeasure() {
  return (
    <CrudPage<UnitOfMeasure, UnitOfMeasureFormValues, UnitOfMeasureInput>
      title="Units of Measure"
      subtitle="The units your products are measured and sold in. Level 1 is the highest (such as Pallet), 5 the lowest (such as Each)."
      singular="unit"
      resource="/api/how-sold"
      schema={unitOfMeasureSchema}
      columns={columns}
      fields={fields}
      inputSchema={unitOfMeasureInputSchema}
      emptyValues={emptyValues}
      toFormValues={(unit) => ({ name: unit.name, level: String(unit.level) })}
      itemName={(unit) => unit.name}
      permissionResource="units"
      searchPlaceholder="Search units…"
    />
  )
}
