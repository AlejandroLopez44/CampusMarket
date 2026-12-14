<!--
  =====================================================================
  CarritoView — Capa VIEW del módulo Carrito.
  ---------------------------------------------------------------------
  Sprint 1: HU-08 Consultar Carrito + paso hacia HU-05 Generar Compra.
  Sprint 2: Modificar cantidad por ítem (− / +), Eliminar ítem individual
            y Vaciar carrito completo con confirmación.

  Funciona tanto para VISITANTE (localStorage + precios/stock reales)
  como para ESTUDIANTE (persistido en PostgreSQL).
  =====================================================================
-->
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import DialogoView from './DialogoView.vue'
import Icono from './Icono.vue'
import { carritoController, type ItemCarrito } from '../control/CarritoClientController'
import { ApiError, formatearBs } from '../control/ApiClient'
import type { BotonDialogo, Destino } from '../control/NavegacionController'

const emit = defineEmits<{ navegar: [destino: Destino] }>()

const carrito = carritoController.estado
const cargando = ref(true)
const error = ref('')
/** Producto cuya cantidad o borrado se está procesando en este instante. */
const procesandoId = ref<number | null>(null)
const toast = ref('')

interface Dialogo {
  titulo: string
  mensaje: string
  tipo: 'info' | 'exito' | 'error' | 'confirmar'
  botones: BotonDialogo[]
  alAccion: (valor: string) => void
}
const dialogo = ref<Dialogo | null>(null)
function resolverDialogo(valor: string): void {
  const actual = dialogo.value
  dialogo.value = null
  actual?.alAccion(valor)
}

function mostrarToast(texto: string): void {
  toast.value = texto
  setTimeout(() => (toast.value = ''), 3000)
}

/** Consulta el carrito (navegador o BD, según el modo) con precios y stock vigentes. */
async function cargar(): Promise<void> {
  cargando.value = true
  error.value = ''
  try {
    await carritoController.consultar()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    error.value = (e as Error).message
  } finally {
    cargando.value = false
  }
}

/** Sprint 2 — Cambia la cantidad de un ítem del carrito (+1, -1 o ajuste directo al stock). */
async function cambiarCantidad(item: ItemCarrito, nuevaCantidad: number): Promise<void> {
  if (nuevaCantidad < 1 || nuevaCantidad > 99 || procesandoId.value !== null) return
  procesandoId.value = item.productoId
  try {
    await carritoController.actualizarCantidad(item.productoId, nuevaCantidad)
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    if (e instanceof ApiError && e.status === 409) {
      dialogo.value = {
        titulo: 'Stock insuficiente',
        mensaje: e.message,
        tipo: 'error',
        botones: [{ texto: 'Aceptar', valor: 'ok' }],
        alAccion: () => cargar(),
      }
    } else {
      dialogo.value = {
        titulo: 'No se pudo actualizar la cantidad',
        mensaje: (e as Error).message,
        tipo: 'error',
        botones: [{ texto: 'Aceptar', valor: 'ok' }],
        alAccion: () => cargar(),
      }
    }
  } finally {
    procesandoId.value = null
  }
}

/** Sprint 2 — Pide confirmación y elimina un solo producto del carrito. */
function solicitarEliminarItem(item: ItemCarrito): void {
  dialogo.value = {
    titulo: '¿Quitar producto del carrito?',
    mensaje: `Se quitará "${item.nombre}" (${item.cantidad} unidad${item.cantidad === 1 ? '' : 'es'}) de tu carrito.`,
    tipo: 'confirmar',
    botones: [
      { texto: 'Cancelar', valor: 'cancelar', estilo: 'secundario' },
      { texto: 'Quitar producto', valor: 'eliminar', estilo: 'peligro' },
    ],
    alAccion: v => v === 'eliminar' && ejecutarEliminarItem(item.productoId),
  }
}

async function ejecutarEliminarItem(productoId: number): Promise<void> {
  procesandoId.value = productoId
  try {
    const r = await carritoController.eliminarItem(productoId)
    mostrarToast(r.mensaje)
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    dialogo.value = {
      titulo: 'No se pudo eliminar el producto',
      mensaje: (e as Error).message,
      tipo: 'error',
      botones: [{ texto: 'Aceptar', valor: 'ok' }],
      alAccion: () => cargar(),
    }
  } finally {
    procesandoId.value = null
  }
}

/** Sprint 2 — Pide confirmación y vacía todo el carrito. */
function solicitarVaciarCarrito(): void {
  dialogo.value = {
    titulo: '¿Vaciar todo tu carrito?',
    mensaje: 'Se eliminarán todos los productos de tu carrito. Esta acción no se puede deshacer.',
    tipo: 'confirmar',
    botones: [
      { texto: 'Cancelar', valor: 'cancelar', estilo: 'secundario' },
      { texto: 'Vaciar carrito', valor: 'vaciar', estilo: 'peligro' },
    ],
    alAccion: v => v === 'vaciar' && ejecutarVaciarCarrito(),
  }
}

async function ejecutarVaciarCarrito(): Promise<void> {
  procesandoId.value = -1
  try {
    await carritoController.vaciar()
    mostrarToast('Se vació tu carrito.')
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    dialogo.value = {
      titulo: 'No se pudo vaciar el carrito',
      mensaje: (e as Error).message,
      tipo: 'error',
      botones: [{ texto: 'Aceptar', valor: 'ok' }],
      alAccion: () => undefined,
    }
  } finally {
    procesandoId.value = null
  }
}

onMounted(cargar)
</script>

<template>
  <section>
    <div class="mb-6 flex flex-wrap items-end justify-between gap-3">
      <div>
        <p class="eyebrow">Tu compra</p>
        <h1 class="mt-1 text-3xl font-extrabold">Carrito de compras</h1>
      </div>
      <button v-if="!cargando && !carrito.vacio" type="button"
              class="btn-secundario !border-red-200 !text-red-600 hover:!bg-red-50"
              :disabled="procesandoId !== null"
              @click="solicitarVaciarCarrito">
        <Icono nombre="basura" :tamano="16" /> Vaciar carrito
      </button>
    </div>

    <!-- Progreso del proceso de compra -->
    <ol class="mb-6 flex items-center gap-2 text-xs font-semibold sm:text-sm" aria-label="Pasos de la compra">
      <li class="flex items-center gap-2 text-marca-700"><span class="flex h-6 w-6 items-center justify-center rounded-full bg-marca-700 text-white">1</span>Carrito</li>
      <li class="h-px flex-1 bg-slate-300" aria-hidden="true" />
      <li class="flex items-center gap-2 text-slate-400"><span class="flex h-6 w-6 items-center justify-center rounded-full bg-slate-200">2</span>Resumen</li>
      <li class="h-px flex-1 bg-slate-300" aria-hidden="true" />
      <li class="flex items-center gap-2 text-slate-400"><span class="flex h-6 w-6 items-center justify-center rounded-full bg-slate-200">3</span>Factura</li>
    </ol>

    <div v-if="cargando" class="tarjeta space-y-4 p-6" aria-label="Cargando carrito">
      <div v-for="n in 2" :key="n" class="flex gap-4"><div class="h-20 w-20 animate-pulse rounded-xl bg-slate-200" /><div class="flex-1 space-y-2"><div class="h-4 w-1/2 animate-pulse rounded bg-slate-200" /><div class="h-3 w-1/3 animate-pulse rounded bg-slate-200" /></div></div>
    </div>

    <div v-else-if="error" class="tarjeta flex flex-col items-center gap-3 p-8 text-center">
      <span class="flex h-12 w-12 items-center justify-center rounded-full bg-red-50 text-red-600"><Icono nombre="alerta" :tamano="24" /></span>
      <p class="font-semibold text-red-700">{{ error }}</p>
      <button class="btn-secundario" @click="cargar"><Icono nombre="actualizar" :tamano="16" /> Reintentar</button>
    </div>

    <!-- Estado vacío -->
    <div v-else-if="carrito.vacio" class="tarjeta flex flex-col items-center gap-3 px-6 py-14 text-center">
      <span class="flex h-16 w-16 items-center justify-center rounded-full bg-marca-50 text-marca-600"><Icono nombre="carrito" :tamano="30" /></span>
      <p class="text-xl font-bold">Tu carrito está vacío</p>
      <p class="max-w-sm text-slate-500">Agrega cuadernos, calculadoras y otros insumos desde el catálogo.</p>
      <button class="btn-primario mt-2" @click="emit('navegar', 'productos')"><Icono nombre="catalogo" :tamano="18" /> Ir al catálogo</button>
    </div>

    <div v-else class="grid gap-6 lg:grid-cols-[1fr_22rem] lg:items-start">
      <!-- Lista de productos -->
      <div class="space-y-3">
        <p v-if="carritoController.esInvitado" class="flex items-start gap-3 rounded-2xl border border-marca-100 bg-marca-50 p-4 text-sm text-marca-800">
          <Icono nombre="info" :tamano="20" />
          <span>Estás comprando como visitante: tu carrito se guarda en este navegador. Para generar la compra deberás iniciar sesión o registrarte.</span>
        </p>

        <ul class="tarjeta divide-y divide-slate-100">
          <li v-for="i in carrito.items" :key="i.productoId" class="flex flex-col gap-3 p-4 sm:flex-row sm:items-start sm:gap-4">
            <img :src="i.imagenUrl" :alt="i.nombre" class="h-20 w-20 shrink-0 rounded-xl object-cover" />
            <div class="min-w-0 flex-1">
              <div class="flex flex-wrap items-start justify-between gap-2">
                <div>
                  <span class="text-[11px] font-bold uppercase tracking-wider text-slate-400">{{ i.codigo }}</span>
                  <h2 class="font-sans font-bold leading-snug">{{ i.nombre }}</h2>
                </div>
                <p class="font-titulo text-lg font-bold text-marca-800">{{ formatearBs(i.subtotal) }}</p>
              </div>
              <p class="mt-0.5 text-sm text-slate-500">
                {{ formatearBs(i.precioUnitario) }} c/u ·
                <span :class="i.stockActual === 0 ? 'font-semibold text-red-600' : 'text-slate-400'">
                  {{ i.stockActual === 0 ? 'Agotado' : `Disponibles: ${i.stockActual}` }}
                </span>
              </p>

              <!-- Controles de cantidad y borrado individual (Sprint 2) -->
              <div class="mt-3 flex flex-wrap items-center justify-between gap-3">
                <div class="inline-flex items-center rounded-xl border border-slate-300 bg-white">
                  <button type="button" class="p-2 text-slate-600 hover:text-tinta disabled:cursor-not-allowed disabled:opacity-40"
                          :disabled="i.cantidad <= 1 || procesandoId !== null"
                          :aria-label="`Restar una unidad de ${i.nombre}`"
                          @click="cambiarCantidad(i, i.cantidad - 1)">
                    <Icono nombre="menos" :tamano="16" />
                  </button>
                  <span class="min-w-10 px-2 text-center text-sm font-bold tabular-nums">{{ i.cantidad }}</span>
                  <button type="button" class="p-2 text-slate-600 hover:text-tinta disabled:cursor-not-allowed disabled:opacity-40"
                          :disabled="i.cantidad >= Math.min(99, i.stockActual) || procesandoId !== null"
                          :aria-label="`Sumar una unidad de ${i.nombre}`"
                          @click="cambiarCantidad(i, i.cantidad + 1)">
                    <Icono nombre="mas" :tamano="16" />
                  </button>
                </div>

                <button type="button"
                        class="btn-fantasma !px-2.5 !py-1.5 !text-xs !text-red-600 hover:!bg-red-50"
                        :disabled="procesandoId !== null"
                        :aria-label="`Eliminar ${i.nombre} del carrito`"
                        @click="solicitarEliminarItem(i)">
                  <Icono nombre="basura" :tamano="15" /> Eliminar
                </button>
              </div>

              <!-- Aviso si el stock bajó desde que se agregó -->
              <div v-if="i.cantidad > i.stockActual" class="mt-2.5 flex flex-wrap items-center justify-between gap-2 rounded-xl bg-red-50 p-2.5 text-sm text-red-700">
                <span class="flex items-center gap-2 font-semibold">
                  <Icono nombre="alerta" :tamano="16" />
                  {{ i.stockActual === 0 ? 'Este producto se agotó. Elimínalo para continuar.' : `Solo quedan ${i.stockActual} unidad(es).` }}
                </span>
                <button v-if="i.stockActual > 0" type="button" class="rounded-lg bg-white px-2.5 py-1 text-xs font-bold text-red-700 shadow-suave hover:bg-red-100"
                        :disabled="procesandoId !== null"
                        @click="cambiarCantidad(i, i.stockActual)">
                  Ajustar a {{ i.stockActual }}
                </button>
              </div>
            </div>
          </li>
        </ul>
      </div>

      <!-- Resumen lateral -->
      <aside class="tarjeta p-5 lg:sticky lg:top-24">
        <h2 class="text-lg font-bold">Resumen</h2>
        <dl class="mt-4 space-y-2 text-sm">
          <div class="flex justify-between"><dt class="text-slate-500">Artículos</dt><dd class="font-semibold tabular-nums">{{ carrito.cantidadTotal }}</dd></div>
          <div class="flex justify-between"><dt class="text-slate-500">Productos distintos</dt><dd class="font-semibold tabular-nums">{{ carrito.items.length }}</dd></div>
        </dl>
        <div class="mt-4 flex items-end justify-between border-t border-slate-200 pt-4">
          <span class="font-semibold">Total</span>
          <span class="whitespace-nowrap font-titulo text-2xl font-extrabold text-marca-800">{{ formatearBs(carrito.total) }}</span>
        </div>
        <div class="mt-5 flex flex-col gap-2">
          <button class="btn-primario !py-3" :disabled="procesandoId !== null" @click="emit('navegar', 'compra')">
            {{ carritoController.esInvitado ? 'Iniciar sesión y generar compra' : 'Generar compra' }} <Icono nombre="derecha" :tamano="18" />
          </button>
          <button class="btn-secundario" @click="emit('navegar', 'productos')"><Icono nombre="izquierda" :tamano="16" /> Seguir comprando</button>
        </div>
        <p class="mt-4 flex items-center gap-2 text-xs text-slate-500"><Icono nombre="escudo" :tamano="16" /> El stock se verifica de nuevo al generar la orden.</p>
      </aside>
    </div>

    <DialogoView v-if="dialogo" :titulo="dialogo.titulo" :mensaje="dialogo.mensaje" :tipo="dialogo.tipo" :botones="dialogo.botones" @accion="resolverDialogo" />

    <div v-if="toast" role="status" class="animar-entrada fixed inset-x-4 bottom-4 z-50 mx-auto flex max-w-sm items-center gap-3 rounded-2xl bg-tinta px-4 py-3 font-semibold text-white shadow-elevada sm:left-auto sm:right-6 sm:mx-0">
      <span class="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-emerald-500"><Icono nombre="check" :tamano="16" :grosor="2.5" /></span>
      {{ toast }}
    </div>
  </section>
</template>
