package com.franco.dev.graphql.personas;

import com.franco.dev.domain.personas.Usuario;
import com.franco.dev.service.personas.LimiteBusquedaFacial;
import com.franco.dev.service.personas.UsuarioService;
import graphql.GraphQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** `usuarioPorEmbedding` del filial: tope de consultas y similitud con dos decimales. */
class UsuarioGraphQLBusquedaFacialTest {

    private static final List<Double> V = Collections.singletonList(0.1);
    private final UsuarioService service = mock(UsuarioService.class);
    private final UsuarioGraphQL graphQL = new UsuarioGraphQL();

    @BeforeEach
    void armar() {
        ReflectionTestUtils.setField(graphQL, "service", service);
        ReflectionTestUtils.setField(graphQL, "limiteBusquedaFacial", new LimiteBusquedaFacial());
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("CAJA1", null));
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void todaConsultaCuentaAunConCoincidencia() {
        when(service.findUsuarioByEmbedding(any(), any())).thenReturn(new UsuarioSimilitudResult(new Usuario(), 0.99));
        for (int i = 0; i < 299; i++) graphQL.usuarioPorEmbedding(V, null);
        when(service.findUsuarioByEmbedding(any(), any())).thenReturn(null);
        assertNull(graphQL.usuarioPorEmbedding(V, null));
        assertThrows(GraphQLException.class, () -> graphQL.usuarioPorEmbedding(V, null));
    }

    @Test
    void similitudConDosDecimales() {
        when(service.findUsuarioByEmbedding(any(), any())).thenReturn(new UsuarioSimilitudResult(new Usuario(), 0.876543));
        assertEquals(0.88, graphQL.usuarioPorEmbedding(V, null).getSimilitud());
    }
}
