package com.franco.dev.graphql.personas;

import com.franco.dev.domain.configuracion.InicioSesion;
import com.franco.dev.domain.personas.Persona;
import com.franco.dev.domain.personas.Role;
import com.franco.dev.domain.personas.Usuario;
import com.franco.dev.graphql.personas.resolver.UsuarioResolver;
import com.franco.dev.service.configuracion.InicioSesionService;
import com.franco.dev.service.personas.LimiteBusquedaFacial;
import com.franco.dev.service.personas.PersonaService;
import com.franco.dev.service.personas.RoleService;
import com.franco.dev.service.personas.UsuarioService;
import com.franco.dev.service.personas.UsuariosResumenService;
import com.franco.dev.service.seguridad.RolSesionService;
import com.franco.dev.service.seguridad.UsuarioSesionService;
import graphql.GraphQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Control de rol en las lecturas de personas y usuarios del filial, detrás de `personas.lecturas.restringidas`. */
class LecturasRestringidasFilialTest {

    private static final Long YO = 1L;
    private static final Long MI_PERSONA = 10L;
    private static final Long OTRO = 2L;
    private static final Long OTRA_PERSONA = 20L;
    private static final List<Double> CARA = Collections.singletonList(0.1);

    private final UsuarioService usuarios = mock(UsuarioService.class);
    private final PersonaService personas = mock(PersonaService.class);
    private final UsuarioSesionService sesion = mock(UsuarioSesionService.class);
    private final RoleService roles = mock(RoleService.class);
    private final UsuariosResumenService resumen = mock(UsuariosResumenService.class);
    private final RolSesionService seg = new RolSesionService();
    private final PersonaGraphQL personaGraphQL = new PersonaGraphQL();
    private final UsuarioGraphQL usuarioGraphQL = new UsuarioGraphQL();
    private Usuario otro;

    @BeforeEach
    void armar() {
        ReflectionTestUtils.setField(seg, "usuarioSesionService", sesion);
        ReflectionTestUtils.setField(seg, "roleService", roles);

        ReflectionTestUtils.setField(personaGraphQL, "service", personas);
        ReflectionTestUtils.setField(personaGraphQL, "usuarioService", usuarios);
        ReflectionTestUtils.setField(personaGraphQL, "rolSesionService", seg);
        ReflectionTestUtils.setField(personaGraphQL, "usuarioSesionService", sesion);

        ReflectionTestUtils.setField(usuarioGraphQL, "service", usuarios);
        ReflectionTestUtils.setField(usuarioGraphQL, "rolSesionService", seg);
        ReflectionTestUtils.setField(usuarioGraphQL, "limiteBusquedaFacial", mock(LimiteBusquedaFacial.class));
        ReflectionTestUtils.setField(usuarioGraphQL, "resumen", resumen);
        ReflectionTestUtils.setField(usuarioGraphQL, "personaGraphQL", personaGraphQL);
        restringidas(true);

        Usuario yo = usuario(YO, MI_PERSONA);
        otro = usuario(OTRO, OTRA_PERSONA);
        when(usuarios.findById(YO)).thenReturn(Optional.of(yo));
        when(usuarios.findById(OTRO)).thenReturn(Optional.of(otro));
        when(usuarios.findByPersonaId(anyLong())).thenReturn(otro);
        when(usuarios.findbyIdOrPersona(anyString())).thenReturn(Collections.singletonList(otro));
        when(usuarios.findAllActivos()).thenReturn(Collections.singletonList(otro));
        when(usuarios.findUsuarioByEmbedding(any(), any())).thenReturn(new UsuarioSimilitudResult(otro, 0.9));
        when(usuarios.getUserImages(anyLong(), anyString())).thenReturn(Collections.singletonList("b64"));
        when(usuarios.existsByNickname(anyString())).thenReturn(true);
        when(personas.findById(anyLong())).thenReturn(Optional.of(new Persona()));
        when(personas.findByAll(anyString())).thenReturn(Collections.singletonList(new Persona()));
        when(personas.findByAll(anyString(), any(Pageable.class))).thenReturn(new PageImpl<>(Collections.emptyList()));
        sesion("PEPE", YO, "CAJERO");
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    private void restringidas(boolean valor) {
        ReflectionTestUtils.setField(personaGraphQL, "lecturasRestringidas", valor);
        ReflectionTestUtils.setField(usuarioGraphQL, "lecturasRestringidas", valor);
    }

    private void sesion(String nick, Long usuarioId, String... nombresDeRol) {
        when(sesion.idDelUsuarioAutenticado()).thenReturn(Optional.ofNullable(usuarioId));
        when(roles.findByUsuarioId(anyLong())).thenReturn(Arrays.asList(Arrays.stream(nombresDeRol).map(n -> {
            Role r = new Role();
            r.setNombre(n);
            return r;
        }).toArray(Role[]::new)));
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(nick, null, "USER"));
    }

    private static Usuario usuario(Long id, Long personaId) {
        Usuario u = new Usuario();
        u.setId(id);
        Persona p = new Persona();
        p.setId(personaId);
        u.setPersona(p);
        return u;
    }

    @Test
    void apagadoNadaCambia() {
        restringidas(false);
        assertTrue(usuarioGraphQL.usuario(OTRO).isPresent());
        assertNotNull(usuarioGraphQL.usuarioPorPersonaId(OTRA_PERSONA));
        assertEquals(1, usuarioGraphQL.usuarioSearch("FU").size());
        assertEquals(1, usuarioGraphQL.usuariosActivos().size());
        assertNotNull(usuarioGraphQL.usuarioPorEmbedding(CARA, Collections.emptyList()));
        assertTrue(personaGraphQL.persona(OTRA_PERSONA).isPresent());
        assertEquals(1, personaGraphQL.personaSearch("FU").size());
        assertNotNull(personaGraphQL.personaSearchPage("FU", 0, 15));
    }

    @Test
    void prendidoSinRolSoloLoPropio() {
        assertTrue(usuarioGraphQL.usuario(YO).isPresent());
        assertNotNull(usuarioGraphQL.usuarioPorPersonaId(MI_PERSONA));
        assertTrue(personaGraphQL.persona(MI_PERSONA).isPresent());

        assertThrows(GraphQLException.class, () -> usuarioGraphQL.usuario(OTRO));
        assertThrows(GraphQLException.class, () -> usuarioGraphQL.usuarioPorPersonaId(OTRA_PERSONA));
        assertThrows(GraphQLException.class, () -> usuarioGraphQL.usuarioSearch("FU"));
        assertThrows(GraphQLException.class, () -> usuarioGraphQL.usuarios(0, 10));
        assertThrows(GraphQLException.class, usuarioGraphQL::usuariosActivos);
        assertThrows(GraphQLException.class, () -> usuarioGraphQL.usuarioPorEmbedding(CARA, Collections.emptyList()));
        assertThrows(GraphQLException.class, () -> personaGraphQL.persona(OTRA_PERSONA));
        assertThrows(GraphQLException.class, () -> personaGraphQL.personaSearch("FU"));
        assertThrows(GraphQLException.class, () -> personaGraphQL.personaSearchPage("FU", 0, 15));
        assertThrows(GraphQLException.class, () -> personaGraphQL.personas(0, 10));
        assertThrows(GraphQLException.class, () -> personaGraphQL.personasPage(0, 10));
        verify(usuarios, never()).findbyIdOrPersona(anyString());
    }

    @Test
    void laCajaSigueBuscandoClienteParaLaFactura() {
        sesion("CAJERO1", YO, "VENTA TOUCH");
        assertEquals(1, personaGraphQL.personaSearch("FU").size());
        assertThrows(GraphQLException.class, () -> usuarioGraphQL.usuarioSearch("FU"));
    }

    @Test
    void conRolDeLecturaOAdminLeeTodo() {
        sesion("RRHH1", YO, "RRHH VER");
        assertTrue(usuarioGraphQL.usuario(OTRO).isPresent());
        assertEquals(1, usuarioGraphQL.usuarioSearch("FU").size());
        assertEquals(1, personaGraphQL.personaSearch("FU").size());
        assertTrue(personaGraphQL.persona(OTRA_PERSONA).isPresent());
        sesion("ADMIN", 3L);
        assertTrue(usuarioGraphQL.usuario(OTRO).isPresent());
        assertNotNull(usuarioGraphQL.usuarioPorEmbedding(CARA, Collections.emptyList()));
    }

    @Test
    void elBuscadorAcotadoEstaAbiertoYSinDocumentoParaQuienNoTieneRol() {
        otro.getPersona().setNombre("FULANO");
        otro.getPersona().setDocumento("4567890");
        when(resumen.buscarUsuarios(anyString(), anyBoolean())).thenReturn(Collections.singletonList(otro));
        List<UsuarioResumen> r = usuarioGraphQL.usuariosResumen("FU");
        assertEquals("FULANO", r.get(0).getPersona().getNombre());
        assertEquals("•••890", r.get(0).getPersona().getDocumentoParcial());
        verify(resumen).buscarUsuarios("FU", false);
        sesion("RRHH1", YO, "RRHH VER");
        usuarioGraphQL.usuariosResumen("FU");
        verify(resumen).buscarUsuarios("FU", true);
    }

    @Test
    void fotosDelTitularORrhhYVerificarUsuarioConRol() {
        assertTrue(usuarioGraphQL.getUsuarioImages(OTRO, "perfil").isEmpty());
        verify(usuarios, never()).getUserImages(anyLong(), anyString());
        assertEquals(1, usuarioGraphQL.getUsuarioImages(YO, "perfil").size());
        assertThrows(GraphQLException.class, () -> usuarioGraphQL.verificarUsuario("PEPE"));

        restringidas(false);
        // Estos dos no dependen del interruptor.
        assertTrue(usuarioGraphQL.getUsuarioImages(OTRO, "perfil").size() == 0);
        assertThrows(GraphQLException.class, () -> usuarioGraphQL.verificarUsuario("PEPE"));

        sesion("RRHH1", YO, "RRHH VER");
        assertEquals(1, usuarioGraphQL.getUsuarioImages(OTRO, "perfil").size());
        assertTrue(usuarioGraphQL.verificarUsuario("PEPE"));
    }

    @Test
    void rolesYSesionDeOtroUsuarioSoloConRol() {
        UsuarioResolver resolver = new UsuarioResolver();
        RoleService rolesDelUsuario = mock(RoleService.class);
        Role caja = new Role();
        caja.setNombre("CAJA");
        when(rolesDelUsuario.findByUsuarioId(anyLong())).thenReturn(Collections.singletonList(caja));
        InicioSesionService sesiones = mock(InicioSesionService.class);
        when(sesiones.findByUsuarioIdAndHoraFinIsNul(anyLong(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.singletonList(new InicioSesion())));
        Environment env = mock(Environment.class);
        when(env.getProperty("sucursalId")).thenReturn("1");
        ReflectionTestUtils.setField(resolver, "roleService", rolesDelUsuario);
        ReflectionTestUtils.setField(resolver, "inicioSesionService", sesiones);
        ReflectionTestUtils.setField(resolver, "env", env);
        ReflectionTestUtils.setField(resolver, "rolSesionService", seg);
        ReflectionTestUtils.setField(resolver, "lecturasRestringidas", true);

        Usuario yo = usuario(YO, MI_PERSONA);
        assertNull(resolver.roles(otro));
        assertNull(resolver.inicioSesion(otro));
        assertEquals(Collections.singletonList("CAJA"), resolver.roles(yo));
        assertNotNull(resolver.inicioSesion(yo));

        sesion("RRHH1", YO, "RRHH GESTIONAR");
        assertNotNull(resolver.roles(otro));

        ReflectionTestUtils.setField(resolver, "lecturasRestringidas", false);
        sesion("PEPE", YO, "CAJERO");
        assertNotNull(resolver.roles(otro));
        assertNotNull(resolver.inicioSesion(otro));
    }
}
