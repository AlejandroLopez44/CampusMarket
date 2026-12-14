<!--
  =====================================================================
  ResenaView — Capa VIEW del módulo Reseñas (modal).
  ---------------------------------------------------------------------
  Sprint 1: HU-01 Consultar Reseña · HU-10 Insertar Reseña.
  Sprint 2:
    • Modificar reseña propia (edición inline con estrellas y contador).
    • Eliminar reseña propia (Estudiante autor) o moderar cualquier reseña
      (Administrador) con confirmación en DialogoView.
  =====================================================================
-->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import DialogoView from './DialogoView.vue'
import Icono from './Icono.vue'
import { resenaController, MAX_CARACTERES_RESENA, type ListaResenas, type Resena } from '../control/ResenaClientController'
import { usuarioController } from '../control/UsuarioClientController'
import { ApiError, formatearFecha } from '../control/ApiClient'
import type { BotonDialogo } from '../control/NavegacionController'

const props = defineProps<{ productoId: number; productoNombre: string }>()
const emit = defineEmits<{ cerrar: [] }>()

const datos = ref<ListaResenas | null>(null)
const cargando = ref(true)
const errorCarga = ref('')

// Formulario HU-10 (nueva reseña)
const texto = ref('')
const calificacion = ref(5)
const enviando = ref(false)
const mensaje = ref<{ tipo: 'exito' | 'error'; texto: string } | null>(null)

// Edición inline Sprint 2
const editandoId = ref<number | null>(null)
const textoEdicion = ref('')
const calificacionEdicion = ref(5)
const errorEdicion = ref('')

const usuarioActual = computed(() => usuarioController.estado.usuario)
const rol = computed(() => usuarioActual.value?.rol ?? null)
const esEstudiante = computed(() => rol.value === 'ESTUDIANTE')
const esAdmin = computed(() => rol.value === 'ADMINISTRADOR')

/** ¿El estudiante autenticado ya publicó una reseña en este producto? */
const yaReseno = computed(() =>
  esEstudiante.value && !!datos.value?.resenas.some(r => r.usuarioId === usuarioActual.value?.id),
)

const restantes = computed(() => MAX_CARACTERES_RESENA - texto.value.length)
const restantesEdicion = computed(() => MAX_CARACTERES_RESENA - textoEdicion.value.length)

/** Calificación promedio de las reseñas listadas (null si no hay). */
const promedio = computed(() => {
  const lista = datos.value?.resenas ?? []
  return lista.length ? lista.reduce((suma, r) => suma + r.calificacion, 0) / lista.length : null
})

const etiquetasEstrellas = ['Muy malo', 'Malo', 'Regular', 'Bueno', 'Excelente']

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

/** HU-01: consulta las reseñas del producto. */
async function cargar(): Promise<void> {
  cargando.value = true
  errorCarga.value = ''
  try {
    datos.value = await resenaController.consultar(props.productoId)
  } catch (e) {
    errorCarga.value = (e as Error).message
  } finally {
    cargando.value = false
  }
}

/** HU-10: publica una nueva reseña. */
async function publicar(): Promise<void> {
  const error = resenaController.validar(texto.value, calificacion.value)
  if (error) {
    mensaje.value = { tipo: 'error', texto: error }
    return
  }
  enviando.value = true
  try {
    const r = await resenaController.insertar(props.productoId, texto.value, calificacion.value)
    mensaje.value = { tipo: 'exito', texto: r.mensaje }
    texto.value = ''
    calificacion.value = 5
    await cargar()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    mensaje.value = { tipo: 'error', texto: (e as Error).message }
  } finally {
    enviando.value = false
  }
}

// ------------------------- Sprint 2: Editar y Eliminar -------------------------

function esAutor(r: Resena): boolean {
  return esEstudiante.value && usuarioActual.value?.id === r.usuarioId
}

function iniciarEdicion(r: Resena): void {
  editandoId.value = r.id
  textoEdicion.value = r.texto
  calificacionEdicion.value = r.calificacion
  errorEdicion.value = ''
  mensaje.value = null
}

function cancelarEdicion(): void {
  editandoId.value = null
  errorEdicion.value = ''
}

async function guardarEdicion(resenaId: number): Promise<void> {
  const error = resenaController.validar(textoEdicion.value, calificacionEdicion.value)
  if (error) {
    errorEdicion.value = error
    return
  }
  enviando.value = true
  errorEdicion.value = ''
  try {
    const r = await resenaController.actualizar(props.productoId, resenaId, textoEdicion.value, calificacionEdicion.value)
    editandoId.value = null
    mensaje.value = { tipo: 'exito', texto: r.mensaje }
    await cargar()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    errorEdicion.value = (e as Error).message
  } finally {
    enviando.value = false
  }
}

function solicitarEliminar(r: Resena): void {
  const moderacion = esAdmin.value
  dialogo.value = {
    titulo: moderacion ? '¿Eliminar reseña por moderación?' : '¿Eliminar tu reseña?',
    mensaje: moderacion
      ? `Se eliminará permanentemente el comentario de "${r.autor}" sobre este producto.`
      : 'Tu comentario y calificación se eliminarán permanentemente de este producto.',
    tipo: 'confirmar',
    botones: [
      { texto: 'Cancelar', valor: 'cancelar', estilo: 'secundario' },
      { texto: 'Eliminar reseña', valor: 'eliminar', estilo: 'peligro' },
    ],
    alAccion: v => v === 'eliminar' && ejecutarEliminar(r.id),
  }
}

async function ejecutarEliminar(resenaId: number): Promise<void> {
  enviando.value = true
  try {
    const r = await resenaController.eliminar(props.productoId, resenaId)
    if (editandoId.value === resenaId) editandoId.value = null
    mensaje.value = { tipo: 'exito', texto: r.mensaje }
    await cargar()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    mensaje.value = { tipo: 'error', texto: (e as Error).message }
  } finally {
    enviando.value = false
  }
}

onMounted(cargar)
</script>

<template>
  <div class="animar-fondo fixed inset-0 z-40 flex items-end justify-center bg-tinta/60 backdrop-blur-sm sm:items-center sm:p-4" @click.self="emit('cerrar')">
    <div class="animar-entrada flex max-h-[92vh] w-full max-w-xl flex-col overflow-hidden rounded-t-3xl bg-white shadow-elevada sm:rounded-3xl" role="dialog" aria-modal="true" :aria-label="`Reseñas de ${productoNombre}`">
      <!-- Cabecera con promedio -->
      <div class="flex items-start justify-between gap-3 border-b border-slate-100 p-6">
        <div class="min-w-0">
          <p class="eyebrow">Reseñas</p>
          <h2 class="mt-1 truncate text-xl font-extrabold">{{ productoNombre }}</h2>
          <p v-if="promedio !== null" class="mt-2 flex items-center gap-2 text-sm text-slate-600">
            <span class="flex text-acento-500">
              <Icono v-for="n in 5" :key="n" nombre="estrella" :tamano="16" :class="n <= Math.round(promedio) ? 'fill-current' : 'text-slate-300'" />
            </span>
            <strong class="text-tinta">{{ promedio.toFixed(1) }}</strong> de 5 · {{ datos?.resenas.length }} reseña(s)
          </p>
        </div>
        <button class="rounded-full p-1.5 text-slate-400 hover:bg-slate-100 hover:text-tinta" aria-label="Cerrar" @click="emit('cerrar')"><Icono nombre="cerrar" /></button>
      </div>

      <div class="flex-1 overflow-y-auto p-6">
        <!-- Aviso de operación reciente -->
        <p v-if="mensaje" :class="['mb-4 flex items-start gap-2 rounded-xl p-3 text-sm font-medium', mensaje.tipo === 'exito' ? 'bg-emerald-50 text-emerald-800' : 'bg-red-50 text-red-700']">
          <Icono :nombre="mensaje.tipo === 'exito' ? 'check' : 'alerta'" :tamano="18" /> {{ mensaje.texto }}
        </p>

        <!-- HU-01: lista o estado vacío -->
        <div v-if="cargando" class="space-y-3"><div v-for="n in 2" :key="n" class="h-20 animate-pulse rounded-2xl bg-slate-100" /></div>
        <p v-else-if="errorCarga" class="flex items-start gap-2 rounded-xl bg-red-50 p-3 text-red-700"><Icono nombre="alerta" :tamano="18" /> {{ errorCarga }}</p>
        <div v-else-if="datos?.vacia" class="flex flex-col items-center gap-2 rounded-2xl bg-slate-50 px-4 py-8 text-center">
          <span class="flex h-12 w-12 items-center justify-center rounded-full bg-white text-slate-400 shadow-suave"><Icono nombre="estrella" :tamano="22" /></span>
          <p class="font-semibold text-slate-600">{{ datos.mensaje }}</p>
        </div>
        <ul v-else class="space-y-3">
          <li v-for="r in datos?.resenas" :key="r.id" class="rounded-2xl border border-slate-200/70 p-4">
            <div class="flex items-center gap-3">
              <span class="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-marca-100 text-sm font-bold text-marca-800">{{ r.autor.charAt(0).toUpperCase() }}</span>
              <div class="min-w-0 flex-1">
                <p class="truncate font-semibold">
                  {{ r.autor }}
                  <span v-if="esAutor(r)" class="ml-1 text-xs font-bold text-marca-600">(Tu reseña)</span>
                </p>
                <p class="text-xs text-slate-500">{{ formatearFecha(r.fecha) }}</p>
              </div>
              <span v-if="editandoId !== r.id" class="flex text-acento-500" :aria-label="`${r.calificacion} de 5 estrellas`">
                <Icono v-for="n in 5" :key="n" nombre="estrella" :tamano="15" :class="n <= r.calificacion ? 'fill-current' : 'text-slate-300'" />
              </span>
            </div>

            <!-- Modo edición inline (Sprint 2, solo autor) -->
            <form v-if="editandoId === r.id" class="mt-3 space-y-3 border-t border-slate-100 pt-3" @submit.prevent="guardarEdicion(r.id)">
              <div class="flex items-center gap-2">
                <div class="flex" role="radiogroup" aria-label="Editar calificación">
                  <button v-for="n in 5" :key="n" type="button" role="radio" :aria-checked="calificacionEdicion === n"
                          :aria-label="`${n} estrellas`" class="p-0.5 transition hover:scale-110" @click="calificacionEdicion = n">
                    <Icono nombre="estrella" :tamano="24" :class="n <= calificacionEdicion ? 'fill-current text-acento-500' : 'text-slate-300'" />
                  </button>
                </div>
                <span class="text-xs font-semibold text-slate-600">{{ etiquetasEstrellas[calificacionEdicion - 1] }}</span>
              </div>
              <textarea v-model="textoEdicion" rows="3" :maxlength="MAX_CARACTERES_RESENA" class="campo" />
              <p v-if="errorEdicion" class="error-texto">{{ errorEdicion }}</p>
              <div class="flex flex-wrap items-center justify-between gap-2">
                <span :class="['text-xs tabular-nums', restantesEdicion < 50 ? 'font-semibold text-red-600' : 'text-slate-500']">
                  {{ restantesEdicion }} caracteres restantes
                </span>
                <div class="flex gap-2">
                  <button type="button" class="btn-secundario !px-3 !py-1.5 !text-xs" @click="cancelarEdicion">Cancelar</button>
                  <button type="submit" :disabled="enviando" class="btn-primario !px-3 !py-1.5 !text-xs">
                    <Icono nombre="check" :tamano="14" /> Guardar cambios
                  </button>
                </div>
              </div>
            </form>

            <!-- Modo lectura + botones de autor / moderación -->
            <template v-else>
              <p class="mt-3 whitespace-pre-line text-sm leading-relaxed text-slate-700">{{ r.texto }}</p>

              <div v-if="esAutor(r)" class="mt-3 flex justify-end gap-2 border-t border-slate-100 pt-2.5">
                <button type="button" class="btn-secundario !px-2.5 !py-1 !text-xs" :disabled="enviando" @click="iniciarEdicion(r)">
                  <Icono nombre="editar" :tamano="14" /> Editar
                </button>
                <button type="button" class="btn-secundario !border-red-200 !px-2.5 !py-1 !text-xs !text-red-600 hover:!bg-red-50" :disabled="enviando" @click="solicitarEliminar(r)">
                  <Icono nombre="basura" :tamano="14" /> Eliminar
                </button>
              </div>
              <div v-else-if="esAdmin" class="mt-3 flex justify-end border-t border-slate-100 pt-2.5">
                <button type="button" class="btn-secundario !border-red-200 !px-2.5 !py-1 !text-xs !text-red-600 hover:!bg-red-50" :disabled="enviando" @click="solicitarEliminar(r)">
                  <Icono nombre="basura" :tamano="14" /> Eliminar (Moderar)
                </button>
              </div>
            </template>
          </li>
        </ul>

        <!-- HU-10: insertar reseña (solo estudiantes que aún no reseñaron este producto) -->
        <p v-if="esEstudiante && yaReseno" class="mt-6 flex items-center gap-2 rounded-xl bg-marca-50 p-3 text-sm text-marca-800">
          <Icono nombre="info" :tamano="18" /> Ya publicaste tu reseña para este producto. Puedes editarla o eliminarla arriba.
        </p>

        <div v-else-if="esEstudiante" class="mt-6 rounded-2xl bg-slate-50 p-5">
          <h3 class="font-bold">Escribe tu reseña</h3>
          <p class="text-xs text-slate-500">Solo puedes reseñar productos que hayas comprado y pagado (una reseña por producto).</p>
          <form class="mt-3 space-y-3" @submit.prevent="publicar">
            <div class="flex items-center gap-3">
              <div class="flex" role="radiogroup" aria-label="Calificación">
                <button v-for="n in 5" :key="n" type="button" role="radio" :aria-checked="calificacion === n" :aria-label="`${n} estrellas: ${etiquetasEstrellas[n - 1]}`"
                        :title="etiquetasEstrellas[n - 1]" class="p-0.5 transition hover:scale-110" @click="calificacion = n">
                  <Icono nombre="estrella" :tamano="28" :class="n <= calificacion ? 'fill-current text-acento-500' : 'text-slate-300'" />
                </button>
              </div>
              <span class="text-sm font-semibold text-slate-600">{{ etiquetasEstrellas[calificacion - 1] }}</span>
            </div>
            <textarea v-model="texto" rows="3" :maxlength="MAX_CARACTERES_RESENA" placeholder="¿Qué te pareció el producto?" class="campo" />
            <div class="flex items-center justify-between gap-3">
              <span :class="['text-xs tabular-nums', restantes < 50 ? 'font-semibold text-red-600' : 'text-slate-500']">{{ restantes }} caracteres restantes</span>
              <button type="submit" :disabled="enviando" class="btn-primario">{{ enviando ? 'Publicando…' : 'Publicar reseña' }}</button>
            </div>
          </form>
        </div>

        <p v-else-if="esAdmin" class="mt-6 flex items-center gap-2 rounded-xl bg-slate-50 p-3 text-sm text-slate-600">
          <Icono nombre="escudo" :tamano="18" /> Modo moderación de administrador: puedes eliminar comentarios inapropiados.
        </p>
        <p v-else class="mt-6 flex items-center gap-2 rounded-xl bg-marca-50 p-3 text-sm text-marca-800">
          <Icono nombre="info" :tamano="18" /> Inicia sesión como estudiante para escribir una reseña de un producto que hayas comprado y pagado.
        </p>
      </div>

      <div class="border-t border-slate-100 p-4 text-right">
        <button class="btn-secundario" @click="emit('cerrar')">OK</button>
      </div>
    </div>

    <DialogoView v-if="dialogo" :titulo="dialogo.titulo" :mensaje="dialogo.mensaje" :tipo="dialogo.tipo" :botones="dialogo.botones" @accion="resolverDialogo" />
  </div>
</template>
