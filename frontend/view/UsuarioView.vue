<!--
  =====================================================================
  UsuarioView — Capa VIEW del módulo Usuario.
  ---------------------------------------------------------------------
  modo="acceso":   HU-07 Registro de Cuenta + Inicio de sesión.
  modo="perfil":   HU-02 Consultar Perfil + Sprint 2: Editar y Eliminar Perfil.
  modo="usuarios": Sprint 2: Panel de Moderación de Usuarios (Administrador).
  =====================================================================
-->
<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import DialogoView from './DialogoView.vue'
import Icono from './Icono.vue'
import {
  usuarioController,
  type ActualizarPerfilDatos,
  type AdminActualizarUsuarioDatos,
  type Perfil,
  type RegistroDatos,
  type UsuarioAdmin,
} from '../control/UsuarioClientController'
import { ApiError, formatearFecha } from '../control/ApiClient'
import type { BotonDialogo, Destino } from '../control/NavegacionController'

const MAX_TELEFONO = usuarioController.maxTelefono

const props = defineProps<{ modo: 'acceso' | 'perfil' | 'usuarios'; motivo?: Destino | null }>()
const emit = defineEmits<{
  navegar: [destino: Destino]
  'sesion-iniciada': []
  cuentaEliminada: []
}>()

const textoMotivo = computed(() => ({
  compra: 'Inicia sesión o regístrate para generar tu compra. Tu carrito se conservará.',
  compras: 'Inicia sesión para ver tus compras.',
  biblioteca: 'Inicia sesión como estudiante para acceder a tu Biblioteca Virtual.',
  perfil: 'Inicia sesión para ver tu perfil.',
} as Partial<Record<Destino, string>>)[props.motivo ?? 'inicio'] ?? null)

/** Diálogo reutilizable para confirmaciones y alertas. */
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

const toast = ref('')
function mostrarToast(texto: string): void {
  toast.value = texto
  setTimeout(() => (toast.value = ''), 3500)
}

// =================== Acceso (registro / login) ===================
const pestana = ref<'registro' | 'login'>('login')
const procesando = ref(false)
const aviso = ref<{ tipo: 'exito' | 'error'; texto: string } | null>(null)

const registro = reactive<RegistroDatos>({ nombre: '', correo: '', telefono: '', password: '', confirmarPassword: '' })
const erroresRegistro = ref<Record<string, string>>({})
const login = reactive({ correo: '', password: '' })
const verClaveLogin = ref(false)
const verClaveRegistro = ref(false)
const verClaveRegistroConfirmar = ref(false)

function cambiarPestana(p: 'registro' | 'login'): void {
  pestana.value = p
  aviso.value = null
  verClaveLogin.value = false
  verClaveRegistro.value = false
  verClaveRegistroConfirmar.value = false
}

async function registrar(): Promise<void> {
  aviso.value = null
  erroresRegistro.value = usuarioController.validarRegistro(registro)
  if (Object.keys(erroresRegistro.value).length > 0) return

  procesando.value = true
  try {
    const r = await usuarioController.registrar(registro)
    login.correo = r.datos.correo
    Object.assign(registro, { nombre: '', correo: '', telefono: '', password: '', confirmarPassword: '' })
    pestana.value = 'login'
    aviso.value = { tipo: 'exito', texto: `${r.mensaje} Ya puedes iniciar sesión.` }
  } catch (e) {
    if (e instanceof ApiError) erroresRegistro.value = e.errores
    aviso.value = { tipo: 'error', texto: (e as Error).message }
  } finally {
    procesando.value = false
  }
}

async function iniciarSesion(): Promise<void> {
  aviso.value = null
  procesando.value = true
  try {
    await usuarioController.iniciarSesion(login.correo, login.password)
    login.password = ''
    emit('sesion-iniciada')
  } catch (e) {
    aviso.value = { tipo: 'error', texto: (e as Error).message }
  } finally {
    procesando.value = false
  }
}

// =================== Perfil propio (HU-02 + Sprint 2) ===================
const perfil = ref<Perfil | null>(null)
const cargandoPerfil = ref(false)
const errorPerfil = ref('')

const editandoPerfil = ref(false)
const formPerfil = reactive<ActualizarPerfilDatos>({
  nombre: '',
  telefono: '',
  passwordActual: '',
  passwordNueva: '',
})
const erroresPerfil = ref<Record<string, string>>({})
const verClavePerfilActual = ref(false)
const verClavePerfilNueva = ref(false)

// Eliminar cuenta propia
const mostrarZonaPeligro = ref(false)
const passwordEliminar = ref('')
const verClaveEliminar = ref(false)
const errorEliminar = ref('')

async function cargarPerfil(): Promise<void> {
  cargandoPerfil.value = true
  errorPerfil.value = ''
  editandoPerfil.value = false
  mostrarZonaPeligro.value = false
  passwordEliminar.value = ''
  verClaveEliminar.value = false
  errorEliminar.value = ''
  try {
    perfil.value = await usuarioController.consultarPerfil()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return // App.vue maneja la expiración global
    errorPerfil.value = 'Error al cargar la información del perfil. Intente nuevamente'
  } finally {
    cargandoPerfil.value = false
  }
}

function iniciarEdicionPerfil(): void {
  if (!perfil.value) return
  formPerfil.nombre = perfil.value.nombre
  formPerfil.telefono = perfil.value.telefono ?? ''
  formPerfil.passwordActual = ''
  formPerfil.passwordNueva = ''
  erroresPerfil.value = {}
  verClavePerfilActual.value = false
  verClavePerfilNueva.value = false
  editandoPerfil.value = true
}

function solicitarGuardarPerfil(): void {
  erroresPerfil.value = usuarioController.validarActualizacionPerfil(formPerfil)
  if (Object.keys(erroresPerfil.value).length > 0) return

  const cambiaClave = (formPerfil.passwordNueva ?? '').trim().length > 0
  dialogo.value = {
    titulo: '¿Guardar cambios en tu perfil?',
    mensaje: `Nombre: ${formPerfil.nombre.trim()}\nTeléfono: ${formPerfil.telefono.trim() || 'No registrado'}${cambiaClave ? '\nTambién se actualizará tu contraseña.' : ''}`,
    tipo: 'confirmar',
    botones: [
      { texto: 'Cancelar', valor: 'cancelar', estilo: 'secundario' },
      { texto: 'Guardar cambios', valor: 'confirmar' },
    ],
    alAccion: v => v === 'confirmar' && guardarPerfil(),
  }
}

async function guardarPerfil(): Promise<void> {
  procesando.value = true
  try {
    const r = await usuarioController.actualizarPerfil(formPerfil)
    perfil.value = r.datos
    editandoPerfil.value = false
    mostrarToast(r.mensaje)
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    if (e instanceof ApiError && Object.keys(e.errores).length > 0) {
      erroresPerfil.value = e.errores
    } else {
      dialogo.value = {
        titulo: 'No se pudo actualizar el perfil',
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

function solicitarEliminarCuenta(): void {
  errorEliminar.value = ''
  if (!passwordEliminar.value.trim()) {
    errorEliminar.value = 'Ingresa tu contraseña actual para confirmar.'
    return
  }
  dialogo.value = {
    titulo: '¿Eliminar tu cuenta permanentemente?',
    mensaje: 'Se eliminarán tu cuenta, tu carrito, tus reseñas y tu historial de compras. Esta acción es irreversible.',
    tipo: 'confirmar',
    botones: [
      { texto: 'Cancelar', valor: 'cancelar', estilo: 'secundario' },
      { texto: 'Sí, eliminar mi cuenta', valor: 'eliminar', estilo: 'peligro' },
    ],
    alAccion: v => v === 'eliminar' && ejecutarEliminarCuenta(),
  }
}

async function ejecutarEliminarCuenta(): Promise<void> {
  procesando.value = true
  errorEliminar.value = ''
  try {
    await usuarioController.eliminarPerfil(passwordEliminar.value)
    passwordEliminar.value = ''
    emit('cuentaEliminada')
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    errorEliminar.value = (e as Error).message
  } finally {
    procesando.value = false
  }
}

// =================== Moderación de Usuarios (Admin, Sprint 2) ===================
const usuarios = ref<UsuarioAdmin[]>([])
const cargandoUsuarios = ref(false)
const errorUsuarios = ref('')
const busquedaUsuarios = ref('')

const usuarioEditando = ref<UsuarioAdmin | null>(null)
const formAdmin = reactive<AdminActualizarUsuarioDatos>({ nombre: '', telefono: '', rol: 'ESTUDIANTE' })
const erroresAdmin = ref<Record<string, string>>({})

const idActual = computed(() => usuarioController.estado.usuario?.id ?? null)

const usuariosFiltrados = computed(() => {
  const q = busquedaUsuarios.value.trim().toLowerCase()
  if (!q) return usuarios.value
  return usuarios.value.filter(
    u => u.nombre.toLowerCase().includes(q) || u.correo.toLowerCase().includes(q) || u.rol.toLowerCase().includes(q),
  )
})

async function cargarUsuarios(): Promise<void> {
  cargandoUsuarios.value = true
  errorUsuarios.value = ''
  try {
    usuarios.value = await usuarioController.listarUsuarios()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    errorUsuarios.value = (e as Error).message
  } finally {
    cargandoUsuarios.value = false
  }
}

function abrirEdicionAdmin(u: UsuarioAdmin): void {
  usuarioEditando.value = u
  formAdmin.nombre = u.nombre
  formAdmin.telefono = u.telefono ?? ''
  formAdmin.rol = u.rol
  erroresAdmin.value = {}
}

function cerrarEdicionAdmin(): void {
  usuarioEditando.value = null
}

async function guardarEdicionAdmin(): Promise<void> {
  if (!usuarioEditando.value) return
  erroresAdmin.value = usuarioController.validarActualizacionAdmin(formAdmin)
  if (Object.keys(erroresAdmin.value).length > 0) return

  const id = usuarioEditando.value.id
  procesando.value = true
  try {
    const r = await usuarioController.actualizarUsuarioAdmin(id, formAdmin)
    usuarioEditando.value = null
    mostrarToast(r.mensaje)
    await cargarUsuarios()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    if (e instanceof ApiError && Object.keys(e.errores).length > 0) {
      erroresAdmin.value = e.errores
    } else {
      dialogo.value = {
        titulo: 'No se pudo actualizar el usuario',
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

function solicitarEliminarAdmin(u: UsuarioAdmin): void {
  dialogo.value = {
    titulo: '¿Eliminar cuenta de usuario?',
    mensaje: `Se eliminará permanentemente a "${u.nombre}" (${u.correo}) junto con sus compras, carrito y reseñas.`,
    tipo: 'confirmar',
    botones: [
      { texto: 'Cancelar', valor: 'cancelar', estilo: 'secundario' },
      { texto: 'Eliminar usuario', valor: 'eliminar', estilo: 'peligro' },
    ],
    alAccion: v => v === 'eliminar' && ejecutarEliminarAdmin(u.id),
  }
}

async function ejecutarEliminarAdmin(id: number): Promise<void> {
  procesando.value = true
  try {
    const r = await usuarioController.eliminarUsuarioAdmin(id)
    mostrarToast(r.mensaje)
    await cargarUsuarios()
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return
    dialogo.value = {
      titulo: 'No se pudo eliminar el usuario',
      mensaje: (e as Error).message,
      tipo: 'error',
      botones: [{ texto: 'Aceptar', valor: 'ok' }],
      alAccion: () => undefined,
    }
  } finally {
    procesando.value = false
  }
}

function inicializarPorModo(): void {
  if (props.modo === 'perfil') cargarPerfil()
  else if (props.modo === 'usuarios') cargarUsuarios()
}

onMounted(inicializarPorModo)
watch(() => props.modo, inicializarPorModo)

const claseCampo = (error?: string) => ['campo', error ? 'campo-error' : '']
</script>

<template>
  <!-- ======================= MODERACIÓN DE USUARIOS (ADMIN, SPRINT 2) ======================= -->
  <section v-if="modo === 'usuarios'">
    <div class="mb-6 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
      <div>
        <p class="eyebrow">Administración</p>
        <h1 class="mt-1 text-3xl font-extrabold">Gestión de usuarios</h1>
        <p class="mt-1 text-slate-500">Moderación de cuentas estudiantiles y permisos de administración</p>
      </div>
      <button class="btn-secundario" :disabled="cargandoUsuarios" @click="cargarUsuarios">
        <Icono nombre="actualizar" :tamano="16" :class="cargandoUsuarios ? 'animate-spin' : ''" /> Actualizar
      </button>
    </div>

    <!-- Buscador rápido -->
    <div class="tarjeta mb-5 p-3 sm:p-4">
      <div class="relative">
        <span class="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400"><Icono nombre="buscar" /></span>
        <input v-model="busquedaUsuarios" type="search" placeholder="Filtrar por nombre, correo o rol…" aria-label="Filtrar usuarios" class="campo !py-2.5 !pl-11" />
      </div>
    </div>

    <div v-if="cargandoUsuarios" class="tarjeta space-y-3 p-6" aria-label="Cargando usuarios">
      <div v-for="n in 4" :key="n" class="h-12 animate-pulse rounded-xl bg-slate-100" />
    </div>

    <div v-else-if="errorUsuarios" class="tarjeta flex flex-col items-center gap-3 p-8 text-center">
      <span class="flex h-12 w-12 items-center justify-center rounded-full bg-red-50 text-red-600"><Icono nombre="alerta" :tamano="24" /></span>
      <p class="font-semibold text-red-700">{{ errorUsuarios }}</p>
      <button class="btn-secundario" @click="cargarUsuarios"><Icono nombre="actualizar" :tamano="16" /> Reintentar</button>
    </div>

    <div v-else-if="usuariosFiltrados.length === 0" class="tarjeta p-10 text-center text-slate-500">
      No se encontraron usuarios con ese criterio.
    </div>

    <template v-else>
      <p class="mb-3 text-sm text-slate-500">{{ usuariosFiltrados.length }} cuenta(s) registrada(s)</p>

      <!-- Vista de escritorio: tabla -->
      <div class="tarjeta hidden overflow-x-auto md:block">
        <table class="w-full text-left text-sm">
          <thead class="border-b border-slate-100 bg-slate-50 text-xs uppercase tracking-wider text-slate-500">
            <tr>
              <th class="px-5 py-3">Usuario</th>
              <th class="px-4 py-3">Rol</th>
              <th class="px-4 py-3">Teléfono</th>
              <th class="px-4 py-3">Registro</th>
              <th class="px-5 py-3 text-right">Acciones</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="u in usuariosFiltrados" :key="u.id" class="hover:bg-slate-50/70">
              <td class="px-5 py-3.5">
                <div class="flex items-center gap-3">
                  <span class="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-marca-100 text-sm font-bold text-marca-800">{{ u.nombre.charAt(0).toUpperCase() }}</span>
                  <div class="min-w-0">
                    <p class="font-semibold text-tinta">
                      {{ u.nombre }}
                      <span v-if="u.id === idActual" class="ml-1 text-xs font-bold text-marca-600">(Tú)</span>
                    </p>
                    <p class="break-all text-xs text-slate-500">{{ u.correo }}</p>
                  </div>
                </div>
              </td>
              <td class="px-4 py-3.5">
                <span :class="['insignia', u.rol === 'ADMINISTRADOR' ? 'bg-acento-100 text-amber-800' : 'bg-marca-50 text-marca-700']">
                  {{ u.rol === 'ADMINISTRADOR' ? 'Administrador' : 'Estudiante' }}
                </span>
              </td>
              <td class="px-4 py-3.5 text-slate-600">{{ u.telefono || 'No registrado' }}</td>
              <td class="px-4 py-3.5 text-slate-500">{{ formatearFecha(u.fechaRegistro) }}</td>
              <td class="px-5 py-3.5 text-right">
                <div class="inline-flex items-center gap-2">
                  <button type="button" class="btn-secundario !px-3 !py-1.5 !text-xs" :disabled="procesando" @click="abrirEdicionAdmin(u)">
                    <Icono nombre="editar" :tamano="14" /> Editar
                  </button>
                  <button type="button" class="btn-secundario !border-red-200 !px-3 !py-1.5 !text-xs !text-red-600 hover:!bg-red-50"
                          :disabled="procesando || u.id === idActual"
                          :title="u.id === idActual ? 'Para eliminar tu propia cuenta usa Mi perfil' : 'Eliminar usuario'"
                          @click="solicitarEliminarAdmin(u)">
                    <Icono nombre="basura" :tamano="14" /> Eliminar
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <!-- Vista móvil: tarjetas -->
      <div class="space-y-3 md:hidden">
        <article v-for="u in usuariosFiltrados" :key="u.id" class="tarjeta space-y-3 p-4">
          <div class="flex items-start justify-between gap-2">
            <div class="min-w-0">
              <p class="font-bold">{{ u.nombre }} <span v-if="u.id === idActual" class="text-xs text-marca-600">(Tú)</span></p>
              <p class="break-all text-xs text-slate-500">{{ u.correo }}</p>
            </div>
            <span :class="['insignia shrink-0', u.rol === 'ADMINISTRADOR' ? 'bg-acento-100 text-amber-800' : 'bg-marca-50 text-marca-700']">
              {{ u.rol === 'ADMINISTRADOR' ? 'Admin' : 'Estudiante' }}
            </span>
          </div>
          <div class="flex flex-wrap gap-x-4 gap-y-1 text-xs text-slate-500">
            <span>Tel.: <strong class="text-slate-700">{{ u.telefono || 'No registrado' }}</strong></span>
            <span>Registro: {{ formatearFecha(u.fechaRegistro) }}</span>
          </div>
          <div class="grid grid-cols-2 gap-2 border-t border-slate-100 pt-2">
            <button type="button" class="btn-secundario !py-2 !text-xs" :disabled="procesando" @click="abrirEdicionAdmin(u)">
              <Icono nombre="editar" :tamano="14" /> Editar
            </button>
            <button type="button" class="btn-secundario !border-red-200 !py-2 !text-xs !text-red-600 hover:!bg-red-50"
                    :disabled="procesando || u.id === idActual"
                    @click="solicitarEliminarAdmin(u)">
              <Icono nombre="basura" :tamano="14" /> Eliminar
            </button>
          </div>
        </article>
      </div>
    </template>

    <!-- Modal editar usuario (Admin) -->
    <div v-if="usuarioEditando" class="animar-fondo fixed inset-0 z-40 flex items-end justify-center bg-tinta/60 backdrop-blur-sm sm:items-center sm:p-4" @click.self="cerrarEdicionAdmin">
      <form class="animar-entrada w-full max-w-lg rounded-t-3xl bg-white p-6 shadow-elevada sm:rounded-3xl" novalidate @submit.prevent="guardarEdicionAdmin">
        <div class="mb-5 flex items-start justify-between gap-3">
          <div class="min-w-0">
            <p class="eyebrow">Moderación</p>
            <h2 class="mt-1 truncate text-xl font-extrabold">Editar usuario</h2>
            <p class="truncate text-xs text-slate-500">{{ usuarioEditando.correo }}</p>
          </div>
          <button type="button" class="rounded-full p-1.5 text-slate-400 hover:bg-slate-100 hover:text-tinta" aria-label="Cerrar" @click="cerrarEdicionAdmin"><Icono nombre="cerrar" /></button>
        </div>

        <div class="space-y-4">
          <div>
            <label class="etiqueta" for="adm-nombre">Nombre completo *</label>
            <input id="adm-nombre" v-model="formAdmin.nombre" maxlength="100" :class="claseCampo(erroresAdmin.nombre)" />
            <p v-if="erroresAdmin.nombre" class="error-texto">{{ erroresAdmin.nombre }}</p>
          </div>
          <div>
            <label class="etiqueta" for="adm-tel">Teléfono</label>
            <input id="adm-tel" v-model="formAdmin.telefono" type="tel" :maxlength="MAX_TELEFONO" placeholder="0414-1234567" :class="claseCampo(erroresAdmin.telefono)" />
            <p v-if="erroresAdmin.telefono" class="error-texto">{{ erroresAdmin.telefono }}</p>
            <p v-else class="ayuda">Opcional. Códigos: 0412, 0414, 0416, 0424, 0426 o 0212.</p>
          </div>
          <div>
            <label class="etiqueta" for="adm-rol">Rol en el sistema *</label>
            <select id="adm-rol" v-model="formAdmin.rol" :class="claseCampo(erroresAdmin.rol)">
              <option value="ESTUDIANTE">Estudiante</option>
              <option value="ADMINISTRADOR">Administrador</option>
            </select>
            <p v-if="erroresAdmin.rol" class="error-texto">{{ erroresAdmin.rol }}</p>
          </div>
        </div>

        <div class="mt-6 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <button type="button" class="btn-secundario" @click="cerrarEdicionAdmin">Cancelar</button>
          <button type="submit" :disabled="procesando" class="btn-primario"><Icono nombre="check" :tamano="18" /> Guardar cambios</button>
        </div>
      </form>
    </div>
  </section>

  <!-- ======================= PERFIL PROPIO (HU-02 + SPRINT 2) ======================= -->
  <section v-else-if="modo === 'perfil'" class="mx-auto max-w-2xl space-y-6">
    <div class="flex flex-wrap items-end justify-between gap-3">
      <div>
        <p class="eyebrow">Tu cuenta</p>
        <h1 class="mt-1 text-3xl font-extrabold">Mi perfil</h1>
      </div>
      <button v-if="perfil && !editandoPerfil" class="btn-primario" @click="iniciarEdicionPerfil">
        <Icono nombre="editar" :tamano="16" /> Editar perfil
      </button>
    </div>

    <div v-if="cargandoPerfil" class="tarjeta flex items-center gap-4 p-6" aria-label="Cargando perfil">
      <div class="h-16 w-16 animate-pulse rounded-full bg-slate-200" />
      <div class="flex-1 space-y-2"><div class="h-4 w-1/2 animate-pulse rounded bg-slate-200" /><div class="h-3 w-1/3 animate-pulse rounded bg-slate-200" /></div>
    </div>

    <div v-else-if="errorPerfil" class="tarjeta flex flex-col items-center gap-3 p-8 text-center">
      <span class="flex h-12 w-12 items-center justify-center rounded-full bg-red-50 text-red-600"><Icono nombre="alerta" :tamano="24" /></span>
      <p class="font-semibold text-red-700">{{ errorPerfil }}</p>
      <button class="btn-peligro" @click="cargarPerfil"><Icono nombre="actualizar" :tamano="16" /> Intentar nuevamente</button>
    </div>

    <template v-else-if="perfil">
      <div class="tarjeta overflow-hidden">
        <!-- Cabecera con avatar -->
        <div class="relative bg-marca-900 px-6 pb-6 pt-8 text-white">
          <div class="pointer-events-none absolute -right-10 -top-16 h-48 w-48 rounded-full bg-marca-500/40 blur-3xl" />
          <div class="relative flex items-center gap-4">
            <div class="flex h-16 w-16 items-center justify-center rounded-2xl bg-acento-400 font-titulo text-2xl font-extrabold text-tinta shadow-suave">
              {{ perfil.nombre.charAt(0).toUpperCase() }}
            </div>
            <div class="min-w-0">
              <h2 class="truncate text-xl font-extrabold">{{ perfil.nombre }}</h2>
              <span class="insignia mt-1 bg-white/15 text-white">{{ perfil.rol === 'ADMINISTRADOR' ? 'Administrador' : 'Estudiante' }}</span>
            </div>
          </div>
        </div>

        <!-- Vista lectura -->
        <dl v-if="!editandoPerfil" class="divide-y divide-slate-100">
          <div class="flex items-center gap-4 px-6 py-4"><span class="text-slate-400"><Icono nombre="perfil" /></span><div class="min-w-0"><dt class="text-xs font-bold uppercase tracking-wider text-slate-500">Nombre</dt><dd class="font-semibold">{{ perfil.nombre }}</dd></div></div>
          <div class="flex items-center gap-4 px-6 py-4"><span class="text-slate-400"><Icono nombre="correo" /></span><div class="min-w-0"><dt class="text-xs font-bold uppercase tracking-wider text-slate-500">Correo UCAB</dt><dd class="break-all font-semibold">{{ perfil.correo }}</dd></div></div>
          <div class="flex items-center gap-4 px-6 py-4"><span class="text-slate-400"><Icono nombre="escudo" /></span><div class="min-w-0"><dt class="text-xs font-bold uppercase tracking-wider text-slate-500">Rol</dt><dd class="font-semibold">{{ perfil.rol === 'ADMINISTRADOR' ? 'Administrador' : 'Estudiante' }}</dd></div></div>
          <div class="flex items-center gap-4 px-6 py-4"><span class="text-slate-400"><Icono nombre="telefono" /></span><div class="min-w-0"><dt class="text-xs font-bold uppercase tracking-wider text-slate-500">Teléfono</dt><dd class="font-semibold">{{ perfil.telefono || 'No registrado' }}</dd></div></div>
        </dl>

        <!-- Formulario de edición de perfil (Sprint 2) -->
        <form v-else class="space-y-4 p-6" novalidate @submit.prevent="solicitarGuardarPerfil">
          <div>
            <label class="etiqueta" for="p-nombre">Nombre completo *</label>
            <input id="p-nombre" v-model="formPerfil.nombre" maxlength="100" :class="claseCampo(erroresPerfil.nombre)" />
            <p v-if="erroresPerfil.nombre" class="error-texto">{{ erroresPerfil.nombre }}</p>
          </div>
          <div>
            <label class="etiqueta" for="p-tel">Teléfono</label>
            <input id="p-tel" v-model="formPerfil.telefono" type="tel" :maxlength="MAX_TELEFONO" placeholder="0414-1234567" :class="claseCampo(erroresPerfil.telefono)" />
            <p v-if="erroresPerfil.telefono" class="error-texto">{{ erroresPerfil.telefono }}</p>
            <p v-else class="ayuda">Opcional. Códigos: 0412, 0414, 0416, 0424, 0426 o 0212 (deja vacío para quitarlo).</p>
          </div>

          <div class="rounded-2xl border border-slate-200 bg-slate-50 p-4">
            <p class="flex items-center gap-2 text-sm font-bold text-tinta">
              <Icono nombre="candado" :tamano="16" /> Cambiar contraseña (opcional)
            </p>
            <p class="mt-0.5 text-xs text-slate-500">Déjalo en blanco si deseas conservar tu contraseña actual.</p>
            <div class="mt-3 grid gap-3 sm:grid-cols-2">
              <div>
                <label class="etiqueta" for="p-pass-act">Contraseña actual</label>
                <div class="relative">
                  <input id="p-pass-act" v-model="formPerfil.passwordActual" :type="verClavePerfilActual ? 'text' : 'password'" autocomplete="current-password" :class="[...claseCampo(erroresPerfil.passwordActual), '!pr-11']" />
                  <button type="button" class="absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1.5 text-slate-400 hover:text-tinta" :aria-label="verClavePerfilActual ? 'Ocultar contraseña actual' : 'Mostrar contraseña actual'" @click="verClavePerfilActual = !verClavePerfilActual">
                    <Icono :nombre="verClavePerfilActual ? 'ojoNo' : 'ojo'" :tamano="18" />
                  </button>
                </div>
                <p v-if="erroresPerfil.passwordActual" class="error-texto">{{ erroresPerfil.passwordActual }}</p>
              </div>
              <div>
                <label class="etiqueta" for="p-pass-nva">Nueva contraseña</label>
                <div class="relative">
                  <input id="p-pass-nva" v-model="formPerfil.passwordNueva" :type="verClavePerfilNueva ? 'text' : 'password'" autocomplete="new-password" placeholder="Mínimo 8 caracteres" :class="[...claseCampo(erroresPerfil.passwordNueva), '!pr-11']" />
                  <button type="button" class="absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1.5 text-slate-400 hover:text-tinta" :aria-label="verClavePerfilNueva ? 'Ocultar contraseña nueva' : 'Mostrar contraseña nueva'" @click="verClavePerfilNueva = !verClavePerfilNueva">
                    <Icono :nombre="verClavePerfilNueva ? 'ojoNo' : 'ojo'" :tamano="18" />
                  </button>
                </div>
                <p v-if="erroresPerfil.passwordNueva" class="error-texto">{{ erroresPerfil.passwordNueva }}</p>
              </div>
            </div>
          </div>

          <div class="flex flex-col-reverse gap-2 pt-2 sm:flex-row sm:justify-end">
            <button type="button" class="btn-secundario" @click="editandoPerfil = false">Cancelar</button>
            <button type="submit" :disabled="procesando" class="btn-primario"><Icono nombre="check" :tamano="18" /> Guardar cambios</button>
          </div>
        </form>
      </div>

      <!-- Zona de peligro: Eliminar mi cuenta (Sprint 2) -->
      <div class="tarjeta border-red-200/80 p-6">
        <div class="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <h3 class="text-base font-bold text-red-700">Eliminar mi cuenta</h3>
            <p class="text-sm text-slate-600">Borra permanentemente tu perfil, carrito, reseñas e historial de órdenes.</p>
          </div>
          <button v-if="!mostrarZonaPeligro" type="button" class="btn-secundario !border-red-200 !text-red-600 hover:!bg-red-50" @click="mostrarZonaPeligro = true">
            <Icono nombre="basura" :tamano="16" /> Eliminar cuenta…
          </button>
        </div>

        <form v-if="mostrarZonaPeligro" class="mt-4 space-y-3 border-t border-red-100 pt-4" @submit.prevent="solicitarEliminarCuenta">
          <div>
            <label class="etiqueta" for="del-pass">Confirma tu contraseña actual *</label>
            <div class="relative">
              <input id="del-pass" v-model="passwordEliminar" :type="verClaveEliminar ? 'text' : 'password'" autocomplete="current-password" placeholder="Ingresa tu contraseña" :class="[...claseCampo(errorEliminar), '!pr-11']" />
              <button type="button" class="absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1.5 text-slate-400 hover:text-tinta" :aria-label="verClaveEliminar ? 'Ocultar contraseña' : 'Mostrar contraseña'" @click="verClaveEliminar = !verClaveEliminar">
                <Icono :nombre="verClaveEliminar ? 'ojoNo' : 'ojo'" :tamano="18" />
              </button>
            </div>
            <p v-if="errorEliminar" class="error-texto">{{ errorEliminar }}</p>
          </div>
          <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
            <button type="button" class="btn-secundario" @click="mostrarZonaPeligro = false; passwordEliminar = ''; verClaveEliminar = false; errorEliminar = ''">Cancelar</button>
            <button type="submit" :disabled="procesando" class="btn-peligro"><Icono nombre="basura" :tamano="16" /> Confirmar eliminación</button>
          </div>
        </form>
      </div>
    </template>

    <button class="btn-secundario w-full" @click="emit('navegar', 'inicio')">
      <Icono nombre="izquierda" :tamano="16" /> Regresar al menú principal
    </button>
  </section>

  <!-- ======================= ACCESO (login / registro HU-07) ======================= -->
  <section v-else class="mx-auto grid max-w-5xl overflow-hidden rounded-3xl bg-white shadow-elevada lg:grid-cols-2">
    <div class="relative hidden overflow-hidden bg-marca-900 p-10 text-white lg:flex lg:flex-col lg:justify-between">
      <div class="pointer-events-none absolute -right-20 -top-24 h-80 w-80 rounded-full bg-marca-500/40 blur-3xl" />
      <div class="pointer-events-none absolute -bottom-24 -left-10 h-72 w-72 rounded-full bg-acento-400/25 blur-3xl" />
      <div class="relative flex items-center gap-2.5">
        <span class="flex h-10 w-10 items-center justify-center rounded-xl bg-white/10 font-titulo font-extrabold text-acento-400">CM</span>
        <span class="font-titulo text-xl font-extrabold">CampusMarket</span>
      </div>
      <div class="relative">
        <h2 class="text-3xl font-extrabold leading-tight">Tu mercado universitario, <span class="text-acento-400">con tu cuenta UCAB.</span></h2>
        <ul class="mt-6 space-y-3 text-marca-100">
          <li class="flex items-center gap-3"><span class="flex h-8 w-8 items-center justify-center rounded-lg bg-white/10"><Icono nombre="etiqueta" :tamano="18" /></span>Precios claros en bolívares</li>
          <li class="flex items-center gap-3"><span class="flex h-8 w-8 items-center justify-center rounded-lg bg-white/10"><Icono nombre="rayo" :tamano="18" /></span>Stock verificado en tiempo real</li>
          <li class="flex items-center gap-3"><span class="flex h-8 w-8 items-center justify-center rounded-lg bg-white/10"><Icono nombre="libro" :tamano="18" /></span>Guías PDF en tu Biblioteca Virtual</li>
        </ul>
      </div>
      <p class="relative text-sm text-marca-200">Solo para correos @est.ucab.edu.ve</p>
    </div>

    <div class="p-6 sm:p-10">
      <h1 class="text-2xl font-extrabold">{{ pestana === 'login' ? 'Bienvenido de vuelta' : 'Crea tu cuenta' }}</h1>
      <p class="mt-1 text-sm text-slate-500">{{ pestana === 'login' ? 'Ingresa con tu correo institucional.' : 'Regístrate en menos de un minuto.' }}</p>

      <div class="mt-6 grid grid-cols-2 rounded-xl bg-slate-100 p-1" role="tablist">
        <button role="tab" :aria-selected="pestana === 'login'" :class="['rounded-lg py-2 text-sm font-bold transition', pestana === 'login' ? 'bg-white text-marca-800 shadow-suave' : 'text-slate-500 hover:text-tinta']" @click="cambiarPestana('login')">Iniciar sesión</button>
        <button role="tab" :aria-selected="pestana === 'registro'" :class="['rounded-lg py-2 text-sm font-bold transition', pestana === 'registro' ? 'bg-white text-marca-800 shadow-suave' : 'text-slate-500 hover:text-tinta']" @click="cambiarPestana('registro')">Registrarse</button>
      </div>

      <p v-if="textoMotivo && !aviso" class="mt-5 flex items-start gap-2 rounded-xl bg-marca-50 p-3 text-sm text-marca-800"><Icono nombre="info" :tamano="18" /> {{ textoMotivo }}</p>
      <p v-if="aviso" :class="['mt-5 flex items-start gap-2 rounded-xl p-3 text-sm font-medium', aviso.tipo === 'exito' ? 'bg-emerald-50 text-emerald-800' : 'bg-red-50 text-red-700']">
        <Icono :nombre="aviso.tipo === 'exito' ? 'check' : 'alerta'" :tamano="18" /> {{ aviso.texto }}
      </p>

      <!-- Login -->
      <form v-if="pestana === 'login'" class="mt-6 space-y-4" @submit.prevent="iniciarSesion">
        <div>
          <label class="etiqueta" for="l-correo">Correo institucional</label>
          <input id="l-correo" v-model="login.correo" type="email" autocomplete="username" placeholder="usuario@est.ucab.edu.ve" required :class="claseCampo()" />
        </div>
        <div>
          <label class="etiqueta" for="l-pass">Contraseña</label>
          <div class="relative">
            <input id="l-pass" v-model="login.password" :type="verClaveLogin ? 'text' : 'password'" autocomplete="current-password" required :class="[...claseCampo(), '!pr-11']" />
            <button type="button" class="absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1.5 text-slate-400 hover:text-tinta" :aria-label="verClaveLogin ? 'Ocultar contraseña' : 'Mostrar contraseña'" @click="verClaveLogin = !verClaveLogin">
              <Icono :nombre="verClaveLogin ? 'ojoNo' : 'ojo'" :tamano="18" />
            </button>
          </div>
        </div>
        <button type="submit" :disabled="procesando" class="btn-primario w-full !py-3">{{ procesando ? 'Entrando…' : 'Entrar' }}</button>
        <p class="text-center text-sm text-slate-500">¿No tienes cuenta? <button type="button" class="font-semibold text-marca-700 hover:underline" @click="cambiarPestana('registro')">Regístrate</button></p>
      </form>

      <!-- Registro (HU-07) -->
      <form v-else class="mt-6 space-y-4" novalidate @submit.prevent="registrar">
        <div>
          <label class="etiqueta" for="r-nombre">Nombre completo *</label>
          <input id="r-nombre" v-model="registro.nombre" maxlength="100" autocomplete="name" placeholder="Ej. Ana Rodríguez" :class="claseCampo(erroresRegistro.nombre)" />
          <p v-if="erroresRegistro.nombre" class="error-texto">{{ erroresRegistro.nombre }}</p>
        </div>
        <div>
          <label class="etiqueta" for="r-correo">Correo institucional *</label>
          <input id="r-correo" v-model="registro.correo" type="email" maxlength="120" autocomplete="email" placeholder="usuario@est.ucab.edu.ve" :class="claseCampo(erroresRegistro.correo)" />
          <p v-if="erroresRegistro.correo" class="error-texto">{{ erroresRegistro.correo }}</p>
        </div>
        <div>
          <label class="etiqueta" for="r-tel">Teléfono</label>
          <input id="r-tel" v-model="registro.telefono" type="tel" inputmode="tel" autocomplete="tel" placeholder="0414-1234567"
                 :maxlength="MAX_TELEFONO" :class="claseCampo(erroresRegistro.telefono)" />
          <p v-if="erroresRegistro.telefono" class="error-texto">{{ erroresRegistro.telefono }}</p>
          <p v-else class="ayuda">Opcional. Códigos: 0412, 0414, 0416, 0424, 0426 o 0212.</p>
        </div>
        <div class="grid gap-4 sm:grid-cols-2">
          <div>
            <label class="etiqueta" for="r-pass">Contraseña *</label>
            <div class="relative">
              <input id="r-pass" v-model="registro.password" :type="verClaveRegistro ? 'text' : 'password'" autocomplete="new-password" :class="[...claseCampo(erroresRegistro.password), '!pr-11']" />
              <button type="button" class="absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1.5 text-slate-400 hover:text-tinta" :aria-label="verClaveRegistro ? 'Ocultar contraseña' : 'Mostrar contraseña'" @click="verClaveRegistro = !verClaveRegistro">
                <Icono :nombre="verClaveRegistro ? 'ojoNo' : 'ojo'" :tamano="18" />
              </button>
            </div>
            <p v-if="erroresRegistro.password" class="error-texto">{{ erroresRegistro.password }}</p>
            <p v-else class="ayuda">Mínimo 8 caracteres.</p>
          </div>
          <div>
            <label class="etiqueta" for="r-pass2">Confirmar contraseña *</label>
            <div class="relative">
              <input id="r-pass2" v-model="registro.confirmarPassword" :type="verClaveRegistroConfirmar ? 'text' : 'password'" autocomplete="new-password" :class="[...claseCampo(erroresRegistro.confirmarPassword), '!pr-11']" />
              <button type="button" class="absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1.5 text-slate-400 hover:text-tinta" :aria-label="verClaveRegistroConfirmar ? 'Ocultar confirmación' : 'Mostrar confirmación'" @click="verClaveRegistroConfirmar = !verClaveRegistroConfirmar">
                <Icono :nombre="verClaveRegistroConfirmar ? 'ojoNo' : 'ojo'" :tamano="18" />
              </button>
            </div>
            <p v-if="erroresRegistro.confirmarPassword" class="error-texto">{{ erroresRegistro.confirmarPassword }}</p>
          </div>
        </div>
        <button type="submit" :disabled="procesando" class="btn-primario w-full !py-3"><Icono nombre="usuarioMas" :tamano="18" /> {{ procesando ? 'Creando cuenta…' : 'Crear cuenta' }}</button>
      </form>
    </div>
  </section>

  <DialogoView v-if="dialogo" :titulo="dialogo.titulo" :mensaje="dialogo.mensaje" :tipo="dialogo.tipo" :botones="dialogo.botones" @accion="resolverDialogo" />

  <div v-if="toast" role="status" class="animar-entrada fixed inset-x-4 bottom-4 z-50 mx-auto flex max-w-sm items-center gap-3 rounded-2xl bg-tinta px-4 py-3 font-semibold text-white shadow-elevada sm:left-auto sm:right-6 sm:mx-0">
    <span class="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-emerald-500"><Icono nombre="check" :tamano="16" :grosor="2.5" /></span>
    {{ toast }}
  </div>
</template>
