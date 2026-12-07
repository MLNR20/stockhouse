import type { FormEventHandler, ReactNode } from 'react'
import warehouseArt from '../assets/warehouse.svg'

export const authInputClass =
  'mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm outline-none focus:border-blue-500 focus:ring-1 focus:ring-blue-500'

export const authButtonClass =
  'w-full rounded-md bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700 disabled:opacity-60'

function Brand({ className }: { className: string }) {
  return (
    <div className={`items-center gap-3 ${className}`}>
      <img src="/favicon.svg" alt="" className="h-10 w-10" />
      <span className="text-xl font-bold tracking-tight">Stockwise</span>
    </div>
  )
}

/** The layout of the signed-out pages: a warehouse aisle on the left half, the form on the right. */
export default function AuthCard({
  title,
  subtitle,
  onSubmit,
  children,
}: {
  title: string
  subtitle: string
  onSubmit: FormEventHandler<HTMLFormElement>
  children: ReactNode
}) {
  return (
    <div className="grid min-h-screen bg-white lg:grid-cols-2">
      {/* Hidden on narrow screens, where the form takes the full width. */}
      <aside className="sticky top-0 hidden h-screen overflow-hidden bg-slate-900 text-white lg:block">
        <img src={warehouseArt} alt="" className="absolute inset-0 h-full w-full object-cover" />
        <div className="absolute inset-0 bg-gradient-to-t from-slate-950/90 via-slate-950/20 to-slate-950/60" />
        <div className="relative flex h-full flex-col justify-between p-10">
          <Brand className="flex" />
          <p className="max-w-md text-3xl font-bold leading-tight">Every shelf, box and shipment in one place.</p>
        </div>
      </aside>

      <main className="flex items-center justify-center px-6 py-10">
        <form onSubmit={onSubmit} noValidate className="w-full max-w-sm space-y-4">
          <Brand className="flex text-slate-900 lg:hidden" />
          <div>
            <h1 className="text-2xl font-semibold text-slate-900">{title}</h1>
            <p className="mt-1 text-sm text-slate-500">{subtitle}</p>
          </div>
          {children}
        </form>
      </main>
    </div>
  )
}
