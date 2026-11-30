package com.franco.dev.graphql.personas;

import com.franco.dev.service.seguridad.RolSesionService;
import com.franco.dev.domain.personas.Role;
import com.franco.dev.domain.personas.Usuario;
import com.franco.dev.domain.personas.UsuarioRole;
import com.franco.dev.graphql.personas.input.UsuarioInput;
import com.franco.dev.service.personas.PersonaService;
import com.franco.dev.service.personas.RoleService;
import com.franco.dev.service.personas.UsuarioRoleService;
import com.franco.dev.service.personas.UsuarioService;
import com.franco.dev.service.utils.ImageService;
import graphql.kickstart.tools.GraphQLMutationResolver;
import graphql.kickstart.tools.GraphQLQueryResolver;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class UsuarioGraphQL implements GraphQLQueryResolver, GraphQLMutationResolver {

    @Autowired
    private RolSesionService rolSesionService;

    @Autowired
    private com.franco.dev.service.personas.LimiteBusquedaFacial limiteBusquedaFacial;

    @Autowired
    private UsuarioService service;

    @Autowired
    private PersonaService personaService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private UsuarioRoleService usuarioRoleService;

    public Optional<Usuario> usuario(Long id) {
        return service.findById(id);
    }

    public Usuario usuarioPorPersonaId(Long id) {
        return service.findByPersonaId(id);
    }

    public List<Usuario> usuarioSearch(String texto) {
        return service.findbyIdOrPersona(texto);
    }

    public List<Usuario> usuarios(int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return service.findAll(pageable);
    }

    public Usuario saveUsuario(UsuarioInput input) {
        rolSesionService.exigirAdmin();
        ModelMapper m = new ModelMapper();
        Usuario e = m.map(input, Usuario.class);
        if (input.getUsuarioId() != null)
            e.setUsuario(service.findById(input.getUsuarioId()).orElse(null));
        if (input.getPersonaId() != null)
            e.setPersona(personaService.findById(input.getPersonaId()).orElse(null));
        return service.save(e);
    }

    public Boolean deleteUsuario(Long id) {
        rolSesionService.exigirAdmin();
        return service.deleteById(id);
    }

    public Long countUsuario() {
        return service.count();
    }

    public Boolean verificarUsuario(String nickname) {
        return service.existsByNickname(nickname);
    }

    public List<Usuario> usuariosActivos() {
        return service.findAllActivos();
    }

    /** Cuentan todas las búsquedas; la similitud va con dos decimales, como en el central. */
    public UsuarioSimilitudResult usuarioPorEmbedding(List<Double> embedding, List<Integer> excludeIds) {
        limiteBusquedaFacial.exigirDisponible();
        UsuarioSimilitudResult r = service.findUsuarioByEmbedding(embedding, excludeIds);
        if (r == null || r.getSimilitud() == null) return r;
        return new UsuarioSimilitudResult(r.getUsuario(), Math.round(r.getSimilitud() * 100.0) / 100.0);
    }

    public List<String> getUsuarioImages(Long id, String type) {
        return service.getUserImages(id, type);
    }

    public Boolean saveUsuarioImage(Long id, String type, String image, List<Double> embedding)
            throws java.io.IOException {
        rolSesionService.exigirAdmin();
        return service.saveUserImage(id, type, image, embedding);
    }
}
