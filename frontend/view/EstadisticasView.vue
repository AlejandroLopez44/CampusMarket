<!--
  =====================================================================
  EstadisticasView — Capa VIEW del panel del Administrador.
  ---------------------------------------------------------------------
  Épica "Gestión de compras (Consultar)" del Administrador + Sprint 2:
    • Ventas (órdenes pagadas), monto pendiente de cobro y ticket promedio.
    • Alertas de inventario: agotados y stock bajo.
    • Productos más vendidos (incluye snapshot histórico) y ventas de 7 días
      con alturas apiladas normalizadas (nunca exceden 100%).
    • Accesos rápidos a Compras, Usuarios y Catálogo.
  =====================================================================
-->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { estadisticasController, type Estadisticas, type OrdenReciente, type VentaDia } from '../control/EstadisticasClientController'
import { ApiError, formatearBs, formatearFecha } from '../control/ApiClient'
import Icono from './Icono.vue'
import type { Destino } from '../control/NavegacionController'

const emit = defineEmits<{ navegar: [destino: Destino] }>()

const datos = ref<Estadisticas | null>(null)
const cargando = ref(true)
const error = ref('')

/** Pide las estadísticas al backend. Se puede repetir con "Actualizar". */
async function cargar(): Promise<void> {
  cargando.value = true
  error.value = ''
  try {
    datos.value = await estadisticasController.obtener()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    error.value = (e as Error).message
  } finally {
    cargando.value = false
  }
}

/** Escala del gráfico: el día con más ventas ocupa el 100 % de la altura. */
const maximo = computed(() => (datos.value ? estadisticasController.maximoDiario(datos.value.ventasUltimos7Dias) : 1))

/**
 * Calcula las alturas apiladas (pagado + pendiente) de un día garantizando
 * que la suma jamás supere el 100 % de la altura del contenedor.
 */
function alturasBarra(d: VentaDia): { pagado: string; pendiente: string } {
  const pagado = Math.max(0, Number(d.pagado))
  const pendiente = Math.max(0, Number(d.pendiente))
  const totalDia = pagado + pendiente
  if (totalDia <= 0) return { pagado: '0%', pendiente: '0%' }

  const totalPct = Math.min(100, Math.max((totalDia / maximo.value) * 100, 3))
  if (pagado > 0 && pendiente === 0) return { pagado: `${totalPct}%`, pendiente: '0%' }
  if (pendiente > 0 && pagado === 0) return { pagado: '0%', pendiente: `${totalPct}%` }

  let pagadoPct = (pagado / totalDia) * totalPct
  let pendientePct = totalPct - pagadoPct
  if (totalPct >= 4) {
    if (pagadoPct < 2) {
      pagadoPct = 2
      pendientePct = totalPct - 2
    } else if (pendientePct < 2) {
      pendientePct = 2
      pagadoPct = totalPct - 2
    }
  }
  return { pagado: `${pagadoPct}%`, pendiente: `${pendientePct}%` }
}

/** Colores del estado de una orden (solo presentación). */
const claseEstado = (estado: OrdenReciente['estado']) => ({
  PENDIENTE_PAGO: 'bg-amber-100 text-amber-800',
  PAGADA: 'bg-emerald-100 text-emerald-800',
  CANCELADA: 'bg-red-100 text-red-800',
}[estado])

onMounted(cargar)
</script>

<template>
  <section>
    <div class="mb-6 flex flex-col gap-3 lg:flex-row lg:items-end lg:justify-between">
      <div>
        <p class="eyebrow">Administración</p>
        <h1 class="mt-1 text-3xl font-extrabold">Panel del negocio</h1>
        <p class="mt-1 text-slate-500">Ventas, inventario, órdenes y comunidad de CampusMarket · Montos en bolívares</p>
      </div>
      <div class="flex flex-wrap gap-2">
        <button class="btn-secundario" :disabled="cargando" @click="cargar">
          <Icono nombre="actualizar" :tamano="16" :class="cargando ? 'animate-spin' : ''" /> Actualizar
        </button>
        <button class="btn-secundario" @click="emit('navegar', 'compras')">
          <Icono nombre="compras" :tamano="16" /> Compras
        </button>
        <button class="btn-secundario" @click="emit('navegar', 'usuarios')">
          <Icono nombre="usuarios" :tamano="16" /> Usuarios
        </button>
        <button class="btn-primario" @click="emit('navegar', 'productos')">
          <Icono nombre="catalogo" :tamano="16" /> Gestionar catálogo
        </button>
      </div>
    </div>

    <p v-if="cargando && !datos" class="py-10 text-center text-slate-500">Calculando estadísticas…</p>
    <div v-else-if="error" class="rounded-xl bg-red-50 p-6 text-center text-red-700">
      {{ error }} <button class="ml-2 font-semibold underline" @click="cargar">Reintentar</button>
    </div>

    <template v-else-if="datos">
      <!-- ===== Indicadores principales ===== -->
      <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <div class="tarjeta p-5">
          <p class="flex items-center justify-between text-sm font-semibold text-slate-500">Ventas (órdenes pagadas) <span class="flex h-9 w-9 items-center justify-center rounded-xl bg-emerald-50 text-emerald-600"><Icono nombre="billete" :tamano="18" /></span></p>
          <p class="mt-2 font-titulo text-2xl font-extrabold tabular-nums text-emerald-600">{{ formatearBs(datos.ventasPagadas) }}</p>
          <p class="text-xs text-slate-500">{{ datos.ordenesPagadas }} orden(es) pagada(s)</p>
        </div>
        <div class="tarjeta p-5">
          <p class="flex items-center justify-between text-sm font-semibold text-slate-500">Pendiente de cobro <span class="flex h-9 w-9 items-center justify-center rounded-xl bg-acento-100 text-amber-700"><Icono nombre="reloj" :tamano="18" /></span></p>
          <p class="mt-2 font-titulo text-2xl font-extrabold tabular-nums text-amber-600">{{ formatearBs(datos.montoPendiente) }}</p>
          <p class="text-xs text-slate-500">{{ datos.ordenesPendientes }} orden(es) pendiente(s) de pago</p>
        </div>
        <div class="tarjeta p-5">
          <p class="flex items-center justify-between text-sm font-semibold text-slate-500">Ticket promedio <span class="flex h-9 w-9 items-center justify-center rounded-xl bg-marca-50 text-marca-700"><Icono nombre="factura" :tamano="18" /></span></p>
          <p class="mt-2 font-titulo text-2xl font-extrabold tabular-nums">{{ formatearBs(datos.ticketPromedio) }}</p>
          <p class="text-xs text-slate-500">{{ datos.ordenesTotales }} orden(es) en total</p>
        </div>
        <button type="button" class="tarjeta p-5 text-left transition hover:-translate-y-0.5 hover:shadow-elevada" @click="emit('navegar', 'usuarios')">
          <span class="flex items-center justify-between text-sm font-semibold text-slate-500">
            Catálogo y comunidad
            <span class="flex h-9 w-9 items-center justify-center rounded-xl bg-slate-100 text-slate-600"><Icono nombre="usuarios" :tamano="18" /></span>
          </span>
          <span class="mt-2 block font-titulo text-2xl font-extrabold tabular-nums">{{ datos.productos }} <span class="text-base font-medium text-slate-500">productos</span></span>
          <span class="block text-xs text-marca-700">{{ datos.estudiantes }} estudiante(s) · Gestionar cuentas →</span>
        </button>
      </div>

      <div class="mt-6 grid gap-6 lg:grid-cols-3">
        <!-- ===== Ventas de los últimos 7 días (barras apiladas normalizadas ≤ 100%) ===== -->
        <div class="tarjeta p-5 lg:col-span-2">
          <div class="mb-4 flex flex-wrap items-center justify-between gap-2">
            <h2 class="font-bold">Ventas de los últimos 7 días</h2>
            <div class="flex gap-3 text-xs text-slate-600">
              <span class="flex items-center gap-1"><span class="inline-block h-3 w-3 rounded-sm bg-emerald-500" /> Pagado</span>
              <span class="flex items-center gap-1"><span class="inline-block h-3 w-3 rounded-sm bg-amber-400" /> Pendiente</span>
            </div>
          </div>
          <div class="flex h-48 items-end gap-2 overflow-hidden border-b border-slate-200">
            <div v-for="d in datos.ventasUltimos7Dias" :key="d.fecha" class="flex h-full flex-1 flex-col justify-end"
                 :title="`${estadisticasController.etiquetaDia(d.fecha)}: pagado ${formatearBs(d.pagado)}, pendiente ${formatearBs(d.pendiente)}, ${d.ordenes} orden(es)`">
              <div class="w-full rounded-t-sm bg-amber-400" :style="{ height: alturasBarra(d).pendiente }" />
              <div class="w-full bg-emerald-500" :style="{ height: alturasBarra(d).pagado }" />
            </div>
          </div>
          <div class="mt-2 flex gap-2">
            <span v-for="d in datos.ventasUltimos7Dias" :key="d.fecha" class="flex-1 text-center text-xs text-slate-500">
              {{ estadisticasController.etiquetaDia(d.fecha) }}
            </span>
          </div>
          <p v-if="datos.ventasUltimos7Dias.every(d => d.ordenes === 0)" class="mt-3 text-center text-sm text-slate-500">
            Aún no hay órdenes en los últimos 7 días.
          </p>
        </div>

        <!-- ===== Alertas de inventario ===== -->
        <div class="tarjeta p-5">
          <div class="mb-1 flex items-center justify-between gap-2">
            <h2 class="font-bold">Inventario</h2>
            <button type="button" class="text-xs font-semibold text-marca-700 hover:underline" @click="emit('navegar', 'productos')">Editar stock</button>
          </div>
          <p class="mb-3 text-sm text-slate-500">
            <span :class="datos.agotados > 0 ? 'font-semibold text-red-600' : ''">{{ datos.agotados }} agotado(s)</span>
            · stock bajo: {{ datos.umbralStockBajo }} unidades o menos
          </p>
          <p v-if="datos.stockBajo.length === 0" class="rounded-lg bg-emerald-50 p-3 text-sm text-emerald-700">Todo el inventario está en niveles adecuados.</p>
          <ul v-else class="divide-y divide-slate-100">
            <li v-for="p in datos.stockBajo" :key="p.id" class="flex items-center justify-between gap-2 py-2">
              <div class="min-w-0">
                <p class="truncate text-sm font-medium">{{ p.nombre }}</p>
                <p class="text-xs text-slate-500">{{ p.codigo }}</p>
              </div>
              <span :class="['rounded-full px-2 py-0.5 text-xs font-bold tabular-nums', p.stock === 0 ? 'bg-red-100 text-red-700' : 'bg-amber-100 text-amber-800']">
                {{ p.stock === 0 ? 'Agotado' : `${p.stock} und.` }}
              </span>
            </li>
          </ul>
        </div>
      </div>

      <div class="mt-6 grid gap-6 lg:grid-cols-3">
        <!-- ===== Más vendidos ===== -->
        <div class="tarjeta p-5">
          <h2 class="mb-3 font-bold">Productos más vendidos</h2>
          <p v-if="datos.masVendidos.length === 0" class="text-sm text-slate-500">Todavía no hay ventas registradas.</p>
          <ol v-else class="space-y-2">
            <li v-for="(p, i) in datos.masVendidos" :key="p.productoId ?? `${p.nombre}-${i}`" class="flex items-center gap-3">
              <span class="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-marca-50 text-sm font-bold text-marca-700">{{ i + 1 }}</span>
              <div class="min-w-0 flex-1">
                <p class="truncate text-sm font-medium">{{ p.nombre }}</p>
                <p class="text-xs text-slate-500 tabular-nums">{{ p.unidades }} und. · {{ formatearBs(p.ingresos) }}</p>
              </div>
            </li>
          </ol>
          <div class="mt-4 border-t border-slate-100 pt-3 text-sm">
            <p class="text-slate-500">Reseñas</p>
            <p class="font-semibold">
              {{ datos.resenas }} reseña(s)
              <template v-if="datos.calificacionPromedio !== null"> · <span class="text-amber-500">★</span> {{ datos.calificacionPromedio }} / 5</template>
            </p>
          </div>
        </div>

        <!-- ===== Órdenes recientes de todos los estudiantes ===== -->
        <div class="tarjeta p-5 lg:col-span-2">
          <div class="mb-3 flex items-center justify-between gap-2">
            <h2 class="font-bold">Órdenes recientes</h2>
            <button type="button" class="btn-fantasma !px-2.5 !py-1 !text-xs" @click="emit('navegar', 'compras')">
              Ver historial y facturas <Icono nombre="derecha" :tamano="14" />
            </button>
          </div>
          <p v-if="datos.ordenesRecientes.length === 0" class="text-sm text-slate-500">Aún no hay órdenes registradas.</p>
          <div v-else class="overflow-x-auto">
            <table class="w-full min-w-[520px] text-left text-sm">
              <thead class="text-xs uppercase text-slate-500">
                <tr><th class="py-2">Orden</th><th class="py-2">Estudiante</th><th class="py-2">Fecha</th><th class="py-2">Estado</th><th class="py-2 text-right">Total</th></tr>
              </thead>
              <tbody class="divide-y divide-slate-100">
                <tr v-for="o in datos.ordenesRecientes" :key="o.id">
                  <td class="py-2 font-medium">{{ o.numeroOrden }}</td>
                  <td class="py-2">{{ o.cliente || 'Usuario eliminado' }}</td>
                  <td class="py-2 text-slate-500">{{ formatearFecha(o.fecha) }}</td>
                  <td class="py-2"><span :class="['rounded-full px-2 py-0.5 text-xs font-bold', claseEstado(o.estado)]">{{ o.estadoEtiqueta }}</span></td>
                  <td class="py-2 text-right font-semibold tabular-nums">{{ formatearBs(o.total) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </template>
  </section>
</template>
