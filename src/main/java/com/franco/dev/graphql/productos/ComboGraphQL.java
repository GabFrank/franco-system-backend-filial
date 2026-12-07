package com.franco.dev.graphql.productos;

import com.franco.dev.domain.productos.Combo;
import com.franco.dev.service.productos.ComboService;
import graphql.kickstart.tools.GraphQLQueryResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ComboGraphQL implements GraphQLQueryResolver {

    private final ComboService service;

    /** Lo usa el buscador del PDV cuando el codigo no es de un producto. */
    public Combo comboPorCodigo(String texto) {
        return service.porCodigo(texto);
    }
}
