<!--
  =====================================================================
  CompraView — Capa VIEW del módulo Compras, Pagos y Biblioteca Virtual.
  ---------------------------------------------------------------------
  modo="generar":    HU-05 Generar Compra (solo estudiantes).
  modo="historial":  HU-09 Consultar Compras (Estudiante = propias;
                     Administrador = todas las del sistema con filtro de estado).
  modo="biblioteca": Sprint 2 Biblioteca Virtual con descarga de PDFs (solo estudiantes).

  También presenta la FACTURA detallada y el formulario modal "Procesar pago"
  con método (Pago Móvil / Transferencia), banco, cédula/teléfono y referencia.
  =====================================================================
-->
<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import DialogoView from './DialogoView.vue'
import Icono from './Icono.vue'
import {
  compraController,
  type Compra,
  type EstadoCompra,
  type Factura,
  type ProcesarPagoDatos,
  type RecursoBiblioteca,
  type ResumenCompra,
} from '../control/CompraClientController'
import { usuarioController } from '../control/UsuarioClientController'
import { ApiError, formatearBs, formatearFecha } from '../control/ApiClient'
import type { BotonDialogo, Destino } from '../control/NavegacionController'

const props = defineProps<{ modo: 'generar' | 'historial' | 'biblioteca' }>()
const emit = defineEmits<{ navegar: [destino: Destino] }>()

const esAdmin = computed(() => usuarioController.estado.usuario?.rol === 'ADMINISTRADOR')

const cargando = ref(true)
const error = ref('')
const resumen = ref<ResumenCompra | null>(null)
const historial = ref<Compra[]>([])
const filtroEstado = ref<'' | EstadoCompra>('')
const abierta = ref<number | null>(null)
const procesando = ref(false)

/** Factura visible (tras generar la orden o al abrirla desde el historial). */
const factura = ref<Factura | null>(null)
const avisoFactura = ref('')

/** Formulario modal de Pago Simulado (Sprint 2). */
const modalPagoAbierto = ref(false)
const formPago = reactive<ProcesarPagoDatos>(compraController.pagoVacio())
const erroresPago = ref<Record<string, string>>({})

/** Biblioteca Virtual (Sprint 2). */
const recursos = ref<RecursoBiblioteca[]>([])
const descargandoId = ref<number | null>(null)
const toast = ref('')

function mostrarToast(texto: string): void {
  toast.value = texto
  setTimeout(() => (toast.value = ''), 3500)
}

interface Dialogo {
  titulo: string
  mensaje: string
  tipo: 'info' | 'exito' | 'error' | 'confirmar'
  botones: BotonDialogo[]
  alAccion: (v: string) => void
}
const dialogo = ref<Dialogo | null>(null)
function resolverDialogo(valor: string): void {
  const d = dialogo.value
  dialogo.value = null
  d?.alAccion(valor)
}

function manejarError(e: unknown): void {
  if (e instanceof ApiError && e.status === 401) return // App.vue gestiona el 401 globalmente
  error.value = (e as Error).message
}

// ======================= HU-05: Generar Compra =======================

async function cargarResumen(): Promise<void> {
  cargando.value = true
  error.value = ''
  try {
    resumen.value = await compraController.resumen()
    if (resumen.value.carritoVacio) {
      dialogo.value = {
        titulo: resumen.value.mensaje,
        mensaje: 'Agrega productos desde el catálogo para generar una compra.',
        tipo: 'info',
        botones: [{ texto: 'Salir', valor: 'salir', estilo: 'secundario' }, { texto: 'OK', valor: 'ok' }],
        alAccion: v => emit('navegar', v === 'ok' ? 'productos' : 'inicio'),
      }
    }
  } catch (e) {
    manejarError(e)
  } finally {
    cargando.value = false
  }
}

function solicitarConfirmacion(): void {
  if (!resumen.value) return
  dialogo.value = {
    titulo: '¿Confirmar la orden de compra?',
    mensaje: `Se registrará una orden por ${formatearBs(resumen.value.total)} con estado "Pendiente de Pago".`,
    tipo: 'confirmar',
    botones: [{ texto: 'Cancelar', valor: 'cancelar', estilo: 'secundario' }, { texto: 'Confirmar orden', valor: 'confirmar' }],
    alAccion: v => v === 'confirmar' && generarOrden(),
  }
}

async function generarOrden(): Promise<void> {
  procesando.value = true
  try {
    const r = await compraController.generar()
    await abrirFactura(r.datos.id, `${r.mensaje}. Te enviamos la confirmación a tu correo UCAB.`)
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    if (e instanceof ApiError && e.status === 409) {
      dialogo.value = {
        titulo: 'Stock insuficiente',
        mensaje: `${e.message}.\nPuedes volver a tu carrito para ajustar las cantidades o eliminar el producto agotado.`,
        tipo: 'error',
        botones: [
          { texto: 'Salir al inicio', valor: 'salir', estilo: 'secundario' },
          { texto: 'Ajustar mi carrito', valor: 'carrito' },
        ],
        alAccion: v => emit('navegar', v === 'carrito' ? 'carrito' : 'inicio'),
      }
    } else if (e instanceof ApiError && e.status === 400) {
      dialogo.value = {
        titulo: 'No se pudo generar la orden',
        mensaje: e.message,
        tipo: 'error',
        botones: [{ texto: 'Salir', valor: 'salir', estilo: 'secundario' }, { texto: 'OK', valor: 'ok' }],
        alAccion: v => emit('navegar', v === 'ok' ? 'productos' : 'inicio'),
      }
    } else manejarError(e)
  } finally {
    procesando.value = false
  }
}

// ======================= Factura y Procesar Pago (Sprint 2) =======================

async function abrirFactura(id: number, aviso = ''): Promise<void> {
  try {
    factura.value = await compraController.factura(id)
    avisoFactura.value = aviso
    modalPagoAbierto.value = false
    window.scrollTo({ top: 0, behavior: 'smooth' })
  } catch (e) {
    manejarError(e)
  }
}

function abrirModalPago(): void {
  Object.assign(formPago, compraController.pagoVacio())
  erroresPago.value = {}
  modalPagoAbierto.value = true
}

function cerrarModalPago(): void {
  modalPagoAbierto.value = false
}

function enviarFormularioPago(): void {
  const f = factura.value
  if (!f) return
  erroresPago.value = compraController.validarPago(formPago)
  if (Object.keys(erroresPago.value).length > 0) return

  const etiquetaMetodo = formPago.metodoPago === 'PAGO_MOVIL' ? 'Pago Móvil' : 'Transferencia Bancaria'
  dialogo.value = {
    titulo: '¿Confirmar registro de pago?',
    mensaje: `Orden: ${f.numeroOrden}\nMonto: ${formatearBs(f.total)}\nMétodo: ${etiquetaMetodo} (${formPago.bancoOrigen})\nPagador: ${formPago.documentoPago.trim()}\nReferencia: ${formPago.referenciaPago.trim()}`,
    tipo: 'confirmar',
    botones: [
      { texto: 'Revisar datos', valor: 'volver', estilo: 'secundario' },
      { texto: 'Confirmar pago', valor: 'pagar' },
    ],
    alAccion: v => v === 'pagar' && ejecutarPago(f.id),
  }
}

async function ejecutarPago(id: number): Promise<void> {
  procesando.value = true
  try {
    const r = await compraController.registrarPagoSimulado(id, formPago)
    factura.value = r.datos
    avisoFactura.value = r.mensaje
    modalPagoAbierto.value = false
    window.scrollTo({ top: 0, behavior: 'smooth' })
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    if (e instanceof ApiError && Object.keys(e.errores).length > 0) {
      erroresPago.value = e.errores
    } else if (e instanceof ApiError && e.status === 409) {
      modalPagoAbierto.value = false
      avisoFactura.value = e.message
    } else {
      dialogo.value = {
        titulo: 'No se pudo procesar el pago',
        mensaje: (e as Error).message,
        tipo: 'error',
        botones: [{ texto: 'Aceptar', valor: 'ok' }],
        alAccion: () => undefined,
      }
    }
  } finally {
    procesando.value = false
  }
}

function cerrarFactura(): void {
  factura.value = null
  avisoFactura.value = ''
  modalPagoAbierto.value = false
  if (props.modo === 'historial') cargarHistorial()
  else emit('navegar', 'compras')
}

// ======================= HU-09 + Sprint 2: Historial (Estudiante y Admin) =======================

const filtrosEstado: { valor: '' | EstadoCompra; texto: string }[] = [
  { valor: '', texto: 'Todas' },
  { valor: 'PENDIENTE_PAGO', texto: 'Pendiente de pago' },
  { valor: 'PAGADA', texto: 'Pagadas' },
  { valor: 'CANCELADA', texto: 'Canceladas' },
]

async function cargarHistorial(): Promise<void> {
  cargando.value = true
  error.value = ''
  try {
    historial.value = await compraController.historial(esAdmin.value ? filtroEstado.value : '')
  } catch (e) {
    manejarError(e)
  } finally {
    cargando.value = false
  }
}

function cambiarFiltroEstado(nuevo: '' | EstadoCompra): void {
  filtroEstado.value = nuevo
  abierta.value = null
  cargarHistorial()
}

// ======================= Sprint 2: Biblioteca Virtual =======================

async function cargarBiblioteca(): Promise<void> {
  cargando.value = true
  error.value = ''
  try {
    recursos.value = await compraController.listarBiblioteca()
  } catch (e) {
    manejarError(e)
  } finally {
    cargando.value = false
  }
}

async function descargarPdf(r: RecursoBiblioteca): Promise<void> {
  if (descargandoId.value !== null) return
  descargandoId.value = r.detalleId
  try {
    await compraController.descargarRecurso(r.compraId, r.detalleId, r.nombreArchivo)
    mostrarToast(`Descargando ${r.nombreArchivo}`)
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    dialogo.value = {
      titulo: 'No se pudo descargar la guía',
      mensaje: (e as Error).message,
      tipo: 'error',
      botones: [{ texto: 'Aceptar', valor: 'ok' }],
      alAccion: () => undefined,
    }
  } finally {
    descargandoId.value = null
  }
}

const claseEstado = (estado: EstadoCompra) => ({
  PENDIENTE_PAGO: 'bg-amber-100 text-amber-800',
  PAGADA: 'bg-emerald-100 text-emerald-800',
  CANCELADA: 'bg-red-100 text-red-800',
}[estado])

const claseCampoPago = (campo: string) => ['campo', erroresPago.value[campo] ? 'campo-error' : '']

function inicializarVista(): void {
  factura.value = null
  avisoFactura.value = ''
  modalPagoAbierto.value = false
  error.value = ''
  if (props.modo === 'generar') cargarResumen()
  else if (props.modo === 'biblioteca') cargarBiblioteca()
  else cargarHistorial()
}

onMounted(inicializarVista)
watch(() => props.modo, inicializarVista)
</script>

<template>
  <section>
    <!-- ============ FACTURA (tras generar la orden o desde el historial) ============ -->
    <template v-if="factura">
      <ol v-if="modo === 'generar'" class="mb-6 flex items-center gap-2 text-xs font-semibold sm:text-sm" aria-label="Pasos de la compra">
        <li class="flex items-center gap-2 text-emerald-700"><span class="flex h-6 w-6 items-center justify-center rounded-full bg-emerald-600 text-white"><Icono nombre="check" :tamano="14" :grosor="3" /></span>Carrito</li>
        <li class="h-px flex-1 bg-emerald-300" aria-hidden="true" />
        <li class="flex items-center gap-2 text-emerald-700"><span class="flex h-6 w-6 items-center justify-center rounded-full bg-emerald-600 text-white"><Icono nombre="check" :tamano="14" :grosor="3" /></span>Resumen</li>
        <li class="h-px flex-1 bg-emerald-300" aria-hidden="true" />
        <li class="flex items-center gap-2 text-marca-700"><span class="flex h-6 w-6 items-center justify-center rounded-full bg-marca-700 text-white">3</span>Factura</li>
      </ol>

      <p v-if="avisoFactura" class="animar-entrada mb-5 flex items-start gap-3 whitespace-pre-line rounded-2xl border border-emerald-200 bg-emerald-50 p-4 font-semibold text-emerald-800">
        <span class="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-emerald-600 text-white"><Icono nombre="check" :tamano="16" :grosor="2.5" /></span>
        {{ avisoFactura }}
      </p>

      <article class="tarjeta overflow-hidden" aria-label="Factura">
        <!-- Cabecera del documento -->
        <header class="flex flex-col gap-4 bg-marca-900 p-6 text-white sm:flex-row sm:items-start sm:justify-between sm:p-8">
          <div class="flex items-center gap-3">
            <span class="flex h-11 w-11 items-center justify-center rounded-xl bg-white/10 font-titulo font-extrabold text-acento-400">CM</span>
            <div>
              <p class="font-titulo text-xl font-extrabold">CampusMarket</p>
              <p class="text-sm text-marca-200">Insumos estudiantiles · UCAB · Gran Caracas</p>
            </div>
          </div>
          <div class="sm:text-right">
            <p class="text-xs font-bold uppercase tracking-widest text-marca-200">Factura</p>
            <h1 class="font-titulo text-xl font-extrabold">N° {{ factura.numeroOrden }}</h1>
            <p class="text-sm text-marca-200">Fecha: {{ formatearFecha(factura.fecha) }}</p>
            <span :class="['insignia mt-2', claseEstado(factura.estado)]">{{ factura.estadoEtiqueta }}</span>
          </div>
        </header>

        <div class="p-6 sm:p-8">
          <!-- Datos del cliente (soporta cuentas eliminadas con snapshot histórico) -->
          <div class="grid gap-3 rounded-2xl bg-slate-50 p-4 text-sm sm:grid-cols-3">
            <p><span class="block text-xs font-bold uppercase tracking-wider text-slate-500">Cliente</span><span class="font-semibold">{{ factura.cliente || 'Usuario eliminado' }}</span></p>
            <p class="break-all"><span class="block text-xs font-bold uppercase tracking-wider text-slate-500">Correo</span>{{ factura.correo || 'Cuenta eliminada' }}</p>
            <p><span class="block text-xs font-bold uppercase tracking-wider text-slate-500">Teléfono</span>{{ factura.telefono || 'No registrado' }}</p>
          </div>

          <!-- Detalle (keys seguras con codigo + índice por si productoId es null) -->
          <div class="mt-6 overflow-x-auto">
            <table class="w-full min-w-[460px] text-left text-sm">
              <thead class="border-b border-slate-200 text-xs uppercase tracking-wider text-slate-500">
                <tr><th class="py-2.5">Producto</th><th class="py-2.5 text-center">Cant.</th><th class="py-2.5 text-right">Precio unit.</th><th class="py-2.5 text-right">Subtotal</th></tr>
              </thead>
              <tbody class="divide-y divide-slate-100">
                <tr v-for="(d, idx) in factura.detalles" :key="`${d.codigo}-${idx}`">
                  <td class="py-3">
                    <span class="block font-medium">{{ d.nombre }}</span>
                    <span class="text-xs text-slate-400">Código: {{ d.codigo }}<template v-if="d.productoId === null"> · Retirado del catálogo</template></span>
                  </td>
                  <td class="py-3 text-center tabular-nums">{{ d.cantidad }}</td>
                  <td class="py-3 text-right tabular-nums text-slate-600">{{ formatearBs(d.precioUnitario) }}</td>
                  <td class="py-3 text-right font-semibold tabular-nums">{{ formatearBs(d.subtotal) }}</td>
                </tr>
              </tbody>
            </table>
          </div>

          <div class="mt-4 flex items-end justify-between border-t-2 border-tinta pt-4">
            <span class="font-semibold">Total · {{ factura.unidades }} unidades</span>
            <span class="whitespace-nowrap font-titulo text-2xl font-extrabold text-marca-800 sm:text-3xl">{{ formatearBs(factura.total) }}</span>
          </div>

          <!-- Comprobante del pago registrado (Sprint 2) -->
          <div v-if="factura.estado === 'PAGADA'" class="mt-6 rounded-2xl border border-emerald-200 bg-emerald-50/70 p-4">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <p class="flex items-center gap-2 text-sm font-bold text-emerald-800">
                <Icono nombre="check" :tamano="18" /> Comprobante de pago registrado
              </p>
              <button v-if="!esAdmin" type="button" class="btn-primario !px-3.5 !py-1.5 !text-xs" @click="emit('navegar', 'biblioteca')">
                <Icono nombre="libro" :tamano="15" /> Ir a Biblioteca Virtual
              </button>
            </div>
            <dl v-if="factura.metodoPago" class="mt-3 grid gap-2 text-xs sm:grid-cols-2 lg:grid-cols-4">
              <div><dt class="font-bold uppercase text-emerald-700/80">Método</dt><dd class="font-semibold text-emerald-950">{{ factura.metodoPagoEtiqueta }}</dd></div>
              <div><dt class="font-bold uppercase text-emerald-700/80">Banco origen</dt><dd class="font-semibold text-emerald-950">{{ factura.bancoOrigen }}</dd></div>
              <div><dt class="font-bold uppercase text-emerald-700/80">Documento / Teléfono</dt><dd class="font-semibold text-emerald-950">{{ factura.documentoPago }}</dd></div>
              <div><dt class="font-bold uppercase text-emerald-700/80">Referencia · Fecha</dt><dd class="font-semibold tabular-nums text-emerald-950">#{{ factura.referenciaPago }}<template v-if="factura.fechaPago"> · {{ formatearFecha(factura.fechaPago) }}</template></dd></div>
            </dl>
          </div>

          <!-- Estado pendiente de pago -->
          <p v-else-if="factura.estado === 'PENDIENTE_PAGO'" class="mt-6 flex items-start gap-3 rounded-2xl bg-acento-100 p-4 text-sm text-amber-900">
            <Icono nombre="reloj" :tamano="20" />
            <span v-if="!esAdmin"><strong>Orden pendiente de pago.</strong> Pulsa "Procesar pago" para registrar tu Pago Móvil o Transferencia Bancaria en bolívares y desbloquear tus guías en la Biblioteca Virtual.</span>
            <span v-else><strong>Orden pendiente de pago.</strong> El estudiante aún no ha registrado el comprobante de pago de esta orden.</span>
          </p>
        </div>
      </article>

      <div class="mt-6 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
        <button class="btn-secundario" @click="emit('navegar', 'inicio')"><Icono nombre="inicio" :tamano="16" /> Volver al inicio</button>
        <button class="btn-secundario" @click="cerrarFactura">
          <Icono :nombre="modo === 'historial' ? 'izquierda' : 'factura'" :tamano="16" /> {{ modo === 'historial' ? (esAdmin ? 'Volver al listado' : 'Volver a mis compras') : 'Ver mis compras' }}
        </button>
        <button v-if="!esAdmin && factura.estado === 'PENDIENTE_PAGO'" :disabled="procesando" class="btn-acento !px-6" @click="abrirModalPago">
          <Icono nombre="billete" :tamano="18" /> Procesar pago
        </button>
      </div>

      <!-- ===== Modal Formulario "Procesar Pago Simulado" (Sprint 2, solo Estudiante) ===== -->
      <div v-if="modalPagoAbierto" class="animar-fondo fixed inset-0 z-40 flex items-end justify-center bg-tinta/60 backdrop-blur-sm sm:items-center sm:p-4" @click.self="cerrarModalPago">
        <form class="animar-entrada max-h-[92vh] w-full max-w-lg overflow-y-auto rounded-t-3xl bg-white p-6 shadow-elevada sm:rounded-3xl sm:p-8" novalidate @submit.prevent="enviarFormularioPago">
          <div class="mb-5 flex items-start justify-between gap-3">
            <div>
              <p class="eyebrow">Orden {{ factura.numeroOrden }}</p>
              <h2 class="mt-1 text-2xl font-extrabold">Procesar pago</h2>
              <p class="text-sm text-slate-500">Registra los datos de tu operación en bolívares.</p>
            </div>
            <button type="button" class="rounded-full p-1.5 text-slate-400 hover:bg-slate-100 hover:text-tinta" aria-label="Cerrar" @click="cerrarModalPago"><Icono nombre="cerrar" /></button>
          </div>

          <!-- Monto bloqueado en Bs. -->
          <div class="mb-5 flex items-center justify-between rounded-2xl bg-marca-50 px-4 py-3.5">
            <span class="text-sm font-semibold text-marca-800">Monto exacto a pagar</span>
            <span class="font-titulo text-2xl font-extrabold text-marca-900">{{ formatearBs(factura.total) }}</span>
          </div>

          <div class="space-y-4">
            <!-- Selector de método -->
            <div>
              <span class="etiqueta">Método de pago *</span>
              <div class="grid grid-cols-2 gap-2" role="radiogroup" aria-label="Método de pago">
                <button type="button" role="radio" :aria-checked="formPago.metodoPago === 'PAGO_MOVIL'"
                        :class="['flex items-center justify-center gap-2 rounded-xl border px-3 py-3 text-sm font-bold transition',
                                 formPago.metodoPago === 'PAGO_MOVIL' ? 'border-marca-600 bg-marca-50 text-marca-800 ring-2 ring-marca-100' : 'border-slate-200 bg-white text-slate-600 hover:bg-slate-50']"
                        @click="formPago.metodoPago = 'PAGO_MOVIL'">
                  <Icono nombre="telefono" :tamano="18" /> Pago Móvil
                </button>
                <button type="button" role="radio" :aria-checked="formPago.metodoPago === 'TRANSFERENCIA'"
                        :class="['flex items-center justify-center gap-2 rounded-xl border px-3 py-3 text-sm font-bold transition',
                                 formPago.metodoPago === 'TRANSFERENCIA' ? 'border-marca-600 bg-marca-50 text-marca-800 ring-2 ring-marca-100' : 'border-slate-200 bg-white text-slate-600 hover:bg-slate-50']"
                        @click="formPago.metodoPago = 'TRANSFERENCIA'">
                  <Icono nombre="banco" :tamano="18" /> Transferencia
                </button>
              </div>
              <p v-if="erroresPago.metodoPago" class="error-texto">{{ erroresPago.metodoPago }}</p>
            </div>

            <!-- Banco origen -->
            <div>
              <label class="etiqueta" for="pg-banco">Banco de origen *</label>
              <select id="pg-banco" v-model="formPago.bancoOrigen" :class="claseCampoPago('bancoOrigen')">
                <option v-for="b in compraController.bancos" :key="b" :value="b">{{ b }}</option>
              </select>
              <p v-if="erroresPago.bancoOrigen" class="error-texto">{{ erroresPago.bancoOrigen }}</p>
            </div>

            <!-- Documento o teléfono del pagador -->
            <div>
              <label class="etiqueta" for="pg-doc">
                {{ formPago.metodoPago === 'PAGO_MOVIL' ? 'Teléfono o Cédula del pagador *' : 'Cédula / RIF del titular *' }}
              </label>
              <input id="pg-doc" v-model="formPago.documentoPago" maxlength="30"
                     :placeholder="formPago.metodoPago === 'PAGO_MOVIL' ? 'Ej. 0414-1234567 o V-28123456' : 'Ej. V-28123456'"
                     :class="claseCampoPago('documentoPago')" />
              <p v-if="erroresPago.documentoPago" class="error-texto">{{ erroresPago.documentoPago }}</p>
            </div>

            <!-- Número de referencia -->
            <div>
              <label class="etiqueta" for="pg-ref">Número de referencia bancaria *</label>
              <input id="pg-ref" v-model="formPago.referenciaPago" inputmode="numeric" maxlength="12"
                     placeholder="6 a 12 dígitos (ej. 84920134)" :class="claseCampoPago('referenciaPago')" />
              <p v-if="erroresPago.referenciaPago" class="error-texto">{{ erroresPago.referenciaPago }}</p>
              <p v-else class="ayuda">Solo números, entre 6 y 12 dígitos.</p>
            </div>
          </div>

          <div class="mt-7 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
            <button type="button" class="btn-secundario" @click="cerrarModalPago">Cancelar</button>
            <button type="submit" :disabled="procesando" class="btn-primario">
              <Icono nombre="check" :tamano="18" /> {{ procesando ? 'Procesando…' : 'Registrar pago' }}
            </button>
          </div>
        </form>
      </div>
    </template>

    <!-- ============ BIBLIOTECA VIRTUAL (SPRINT 2, SOLO ESTUDIANTE) ============ -->
    <template v-else-if="modo === 'biblioteca'">
      <div class="mb-6 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p class="eyebrow">Recursos académicos</p>
          <h1 class="mt-1 text-3xl font-extrabold">Biblioteca Virtual</h1>
          <p class="mt-1 text-slate-500">Guías de estudio y fichas digitales en PDF desbloqueadas con tus compras pagadas</p>
        </div>
        <button class="btn-secundario" :disabled="cargando" @click="cargarBiblioteca">
          <Icono nombre="actualizar" :tamano="16" :class="cargando ? 'animate-spin' : ''" /> Actualizar
        </button>
      </div>

      <div v-if="cargando" class="tarjeta space-y-3 p-6" aria-label="Cargando biblioteca">
        <div v-for="n in 3" :key="n" class="h-16 animate-pulse rounded-xl bg-slate-100" />
      </div>

      <div v-else-if="error" class="tarjeta flex flex-col items-center gap-3 p-8 text-center">
        <span class="flex h-12 w-12 items-center justify-center rounded-full bg-red-50 text-red-600"><Icono nombre="alerta" :tamano="24" /></span>
        <p class="font-semibold text-red-700">{{ error }}</p>
        <button class="btn-secundario" @click="cargarBiblioteca"><Icono nombre="actualizar" :tamano="16" /> Reintentar</button>
      </div>

      <div v-else-if="recursos.length === 0" class="tarjeta flex flex-col items-center gap-3 px-6 py-14 text-center">
        <span class="flex h-16 w-16 items-center justify-center rounded-full bg-marca-50 text-marca-600"><Icono nombre="libro" :tamano="30" /></span>
        <p class="text-xl font-bold">Aún no tienes guías desbloqueadas</p>
        <p class="max-w-md text-slate-500">Al registrar el pago de una orden de compra, aquí aparecerán automáticamente los materiales PDF de tus productos.</p>
        <div class="mt-2 flex flex-wrap justify-center gap-2">
          <button class="btn-primario" @click="emit('navegar', 'compras')"><Icono nombre="factura" :tamano="18" /> Ver mis compras</button>
          <button class="btn-secundario" @click="emit('navegar', 'productos')"><Icono nombre="catalogo" :tamano="18" /> Explorar catálogo</button>
        </div>
      </div>

      <template v-else>
        <p class="mb-3 text-sm text-slate-500">{{ recursos.length }} guía(s) digital(es) disponible(s) para descarga</p>
        <div class="grid gap-4 sm:grid-cols-2">
          <article v-for="r in recursos" :key="r.detalleId" class="tarjeta flex flex-col justify-between gap-4 p-5 transition hover:shadow-elevada">
            <div class="flex items-start gap-3.5">
              <span class="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-marca-50 text-marca-700">
                <Icono nombre="libro" :tamano="24" />
              </span>
              <div class="min-w-0 flex-1">
                <div class="flex flex-wrap items-center gap-2">
                  <span class="insignia bg-marca-50 text-marca-700">{{ r.codigoProducto }}</span>
                  <span class="text-xs text-slate-400">PDF · Orden {{ r.numeroOrden }}</span>
                </div>
                <h2 class="mt-1 font-sans text-base font-bold leading-snug text-tinta">{{ r.nombreProducto }}</h2>
                <p class="mt-1 text-xs text-slate-500">Desbloqueado el {{ formatearFecha(r.fechaPago) }}</p>
              </div>
            </div>

            <div class="flex items-center justify-between gap-3 border-t border-slate-100 pt-3">
              <span class="truncate text-xs font-medium text-slate-400">{{ r.nombreArchivo }}</span>
              <button type="button" class="btn-primario shrink-0 !px-3.5 !py-2 !text-xs"
                      :disabled="descargandoId !== null"
                      @click="descargarPdf(r)">
                <Icono nombre="descargar" :tamano="16" />
                {{ descargandoId === r.detalleId ? 'Descargando…' : 'Descargar PDF' }}
              </button>
            </div>
          </article>
        </div>
      </template>
    </template>

    <!-- ============ RESUMEN (HU-05) E HISTORIAL (HU-09 + SPRINT 2) ============ -->
    <template v-else>
      <div class="mb-6 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p class="eyebrow">{{ modo === 'generar' ? 'Tu compra' : (esAdmin ? 'Administración' : 'Historial') }}</p>
          <h1 class="mt-1 text-3xl font-extrabold">
            {{ modo === 'generar' ? 'Resumen de compra' : (esAdmin ? 'Historial de compras (Todos los clientes)' : 'Mis compras') }}
          </h1>
          <p v-if="modo === 'historial' && esAdmin" class="mt-1 text-slate-500">Control global de órdenes, comprobantes de pago y facturación</p>
        </div>
        <button v-if="modo === 'historial'" class="btn-secundario" :disabled="cargando" @click="cargarHistorial">
          <Icono nombre="actualizar" :tamano="16" :class="cargando ? 'animate-spin' : ''" /> Actualizar
        </button>
      </div>

      <!-- Filtro por estado para el Administrador (Sprint 2) -->
      <div v-if="modo === 'historial' && esAdmin" class="tarjeta mb-5 flex gap-2 overflow-x-auto p-3" role="radiogroup" aria-label="Filtrar órdenes por estado">
        <button v-for="f in filtrosEstado" :key="f.valor || 'todas'" type="button" role="radio" :aria-checked="filtroEstado === f.valor"
                :class="['shrink-0 rounded-full px-4 py-1.5 text-sm font-semibold transition',
                         filtroEstado === f.valor ? 'bg-marca-800 text-white shadow-suave' : 'bg-slate-100 text-slate-600 hover:bg-slate-200']"
                @click="cambiarFiltroEstado(f.valor)">
          {{ f.texto }}
        </button>
      </div>

      <!-- Progreso de la compra (paso 2) -->
      <ol v-if="modo === 'generar'" class="mb-6 flex items-center gap-2 text-xs font-semibold sm:text-sm" aria-label="Pasos de la compra">
        <li class="flex items-center gap-2 text-emerald-700"><span class="flex h-6 w-6 items-center justify-center rounded-full bg-emerald-600 text-white"><Icono nombre="check" :tamano="14" :grosor="3" /></span>Carrito</li>
        <li class="h-px flex-1 bg-emerald-300" aria-hidden="true" />
        <li class="flex items-center gap-2 text-marca-700"><span class="flex h-6 w-6 items-center justify-center rounded-full bg-marca-700 text-white">2</span>Resumen</li>
        <li class="h-px flex-1 bg-slate-300" aria-hidden="true" />
        <li class="flex items-center gap-2 text-slate-400"><span class="flex h-6 w-6 items-center justify-center rounded-full bg-slate-200">3</span>Factura</li>
      </ol>

      <div v-if="cargando" class="tarjeta space-y-3 p-6" aria-label="Cargando">
        <div v-for="n in 3" :key="n" class="h-12 animate-pulse rounded-xl bg-slate-100" />
      </div>
      <div v-else-if="error" class="tarjeta flex flex-col items-center gap-3 p-8 text-center">
        <span class="flex h-12 w-12 items-center justify-center rounded-full bg-red-50 text-red-600"><Icono nombre="alerta" :tamano="24" /></span>
        <p class="font-semibold text-red-700">{{ error }}</p>
        <button class="btn-secundario" @click="modo === 'generar' ? cargarResumen() : cargarHistorial()"><Icono nombre="actualizar" :tamano="16" /> Reintentar</button>
      </div>

      <!-- ============ HU-05: Resumen ============ -->
      <div v-else-if="modo === 'generar' && resumen && !resumen.carritoVacio" class="grid gap-6 lg:grid-cols-[1fr_22rem] lg:items-start">
        <div class="tarjeta overflow-hidden">
          <p class="border-b border-slate-100 px-5 py-4 text-sm text-slate-500">{{ resumen.mensaje }}</p>
          <div class="overflow-x-auto">
            <table class="w-full min-w-[440px] text-left text-sm">
              <thead class="bg-slate-50 text-xs uppercase tracking-wider text-slate-500">
                <tr><th class="px-5 py-3">Producto</th><th class="px-3 py-3 text-center">Cant.</th><th class="px-3 py-3 text-right">Precio</th><th class="px-5 py-3 text-right">Subtotal</th></tr>
              </thead>
              <tbody class="divide-y divide-slate-100">
                <tr v-for="(d, idx) in resumen.detalles" :key="`${d.codigo}-${idx}`">
                  <td class="px-5 py-3.5 font-medium">{{ d.nombre }}</td>
                  <td class="px-3 py-3.5 text-center tabular-nums">{{ d.cantidad }}</td>
                  <td class="px-3 py-3.5 text-right tabular-nums text-slate-600">{{ formatearBs(d.precioUnitario) }}</td>
                  <td class="px-5 py-3.5 text-right font-semibold tabular-nums">{{ formatearBs(d.subtotal) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
        <aside class="tarjeta p-5 lg:sticky lg:top-24">
          <h2 class="text-lg font-bold">Total a pagar</h2>
          <p class="mt-2 whitespace-nowrap font-titulo text-2xl font-extrabold text-marca-800 sm:text-3xl">{{ formatearBs(resumen.total) }}</p>
          <p class="mt-1 text-sm text-slate-500">La orden quedará como "Pendiente de Pago".</p>
          <div class="mt-5 flex flex-col gap-2">
            <button :disabled="procesando" class="btn-primario !py-3" @click="solicitarConfirmacion"><Icono nombre="factura" :tamano="18" /> Generar orden</button>
            <button class="btn-secundario" @click="emit('navegar', 'carrito')"><Icono nombre="izquierda" :tamano="16" /> Volver al carrito</button>
          </div>
        </aside>
      </div>

      <!-- ============ HU-09 + Sprint 2: Historial ============ -->
      <template v-else-if="modo === 'historial'">
        <div v-if="historial.length === 0" class="tarjeta flex flex-col items-center gap-3 px-6 py-14 text-center">
          <span class="flex h-16 w-16 items-center justify-center rounded-full bg-marca-50 text-marca-600"><Icono nombre="compras" :tamano="30" /></span>
          <p class="text-xl font-bold">{{ esAdmin ? 'No hay órdenes para este filtro' : 'Aún no tienes compras registradas' }}</p>
          <p class="max-w-sm text-slate-500">
            {{ esAdmin ? 'Cuando los estudiantes generen órdenes, aparecerán aquí.' : 'Cuando generes una orden, aquí verás su factura, su estado y podrás procesar tu pago.' }}
          </p>
          <button v-if="!esAdmin" class="btn-primario mt-2" @click="emit('navegar', 'productos')"><Icono nombre="catalogo" :tamano="18" /> Explorar el catálogo</button>
        </div>

        <ul v-else class="space-y-3">
          <li v-for="c in historial" :key="c.id" class="tarjeta overflow-hidden">
            <button class="flex w-full items-center gap-4 p-4 text-left transition hover:bg-slate-50 sm:p-5" :aria-expanded="abierta === c.id" @click="abierta = abierta === c.id ? null : c.id">
              <span class="hidden h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-marca-50 text-marca-700 sm:flex"><Icono nombre="factura" :tamano="22" /></span>
              <div class="min-w-0 flex-1">
                <p class="font-bold">Orden {{ c.numeroOrden }}</p>
                <p v-if="esAdmin" class="truncate text-xs font-semibold text-marca-700">{{ c.cliente || 'Usuario eliminado' }} · <span class="font-normal text-slate-500">{{ c.correoCliente || 'Cuenta eliminada' }}</span></p>
                <p class="text-sm text-slate-500">
                  {{ formatearFecha(c.fecha) }} · {{ c.detalles.length }} producto(s)
                  <template v-if="c.metodoPagoEtiqueta"> · {{ c.metodoPagoEtiqueta }} (Ref. #{{ c.referenciaPago }})</template>
                </p>
              </div>
              <div class="flex flex-col items-end gap-1">
                <span class="font-titulo font-bold text-marca-800">{{ formatearBs(c.total) }}</span>
                <span :class="['insignia', claseEstado(c.estado)]">{{ c.estadoEtiqueta }}</span>
              </div>
              <span :class="['text-slate-400 transition', abierta === c.id ? 'rotate-90' : '']"><Icono nombre="derecha" :tamano="18" /></span>
            </button>

            <div v-if="abierta === c.id" class="animar-entrada border-t border-slate-100 bg-slate-50/60 px-5 py-4 text-sm">
              <ul class="space-y-1.5">
                <li v-for="(d, idx) in c.detalles" :key="`${d.codigo}-${idx}`" class="flex justify-between gap-3">
                  <span>
                    <span class="font-semibold tabular-nums">{{ d.cantidad }} ×</span> {{ d.nombre }}
                    <span class="text-xs text-slate-400">({{ d.codigo }})</span>
                  </span>
                  <span class="tabular-nums">{{ formatearBs(d.subtotal) }}</span>
                </li>
              </ul>

              <div class="mt-4 flex flex-wrap gap-2">
                <button :class="[!esAdmin && c.estado === 'PENDIENTE_PAGO' ? 'btn-acento' : 'btn-secundario']" @click="abrirFactura(c.id)">
                  <Icono :nombre="!esAdmin && c.estado === 'PENDIENTE_PAGO' ? 'billete' : 'factura'" :tamano="16" />
                  {{ !esAdmin && c.estado === 'PENDIENTE_PAGO' ? 'Ver factura y procesar pago' : 'Ver factura' }}
                </button>
                <button v-if="!esAdmin && c.estado === 'PAGADA'" type="button" class="btn-primario" @click="emit('navegar', 'biblioteca')">
                  <Icono nombre="libro" :tamano="16" /> Biblioteca Virtual
                </button>
              </div>
            </div>
          </li>
        </ul>
        <button class="btn-secundario mt-6 w-full sm:w-auto" @click="emit('navegar', 'inicio')">
          <Icono nombre="izquierda" :tamano="16" /> {{ esAdmin ? 'Volver al panel' : 'Volver al menú principal' }}
        </button>
      </template>
    </template>

    <DialogoView v-if="dialogo" :titulo="dialogo.titulo" :mensaje="dialogo.mensaje" :tipo="dialogo.tipo" :botones="dialogo.botones" @accion="resolverDialogo" />

    <div v-if="toast" role="status" class="animar-entrada fixed inset-x-4 bottom-4 z-50 mx-auto flex max-w-sm items-center gap-3 rounded-2xl bg-tinta px-4 py-3 font-semibold text-white shadow-elevada sm:left-auto sm:right-6 sm:mx-0">
      <span class="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-emerald-500"><Icono nombre="check" :tamano="16" :grosor="2.5" /></span>
      {{ toast }}
    </div>
  </section>
</template>
