package com.franco.dev.graphql.productos.resolver;

import com.franco.dev.domain.productos.Combo;
import com.franco.dev.domain.productos.ComboItem;
import com.franco.dev.service.productos.ComboItemService;
import graphql.kickstart.tools.GraphQLResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ComboResolver implements GraphQLResolver<Combo> {

    private final ComboItemService comboItemService;

    public List<ComboItem> comboItens(Combo c) {
        return comboItemService.findByCombo(c.getId());
    }
}
