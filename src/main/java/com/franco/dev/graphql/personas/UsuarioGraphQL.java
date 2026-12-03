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
import org.springframework.beans.factory.annotation.Value;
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

    @Autowired
    private com.franco.dev.service.personas.UsuariosResumenService resumen;

    @Autowired
    private PersonaGraphQL personaGraphQL;

    /** Ver `PersonaGraphQL#lecturasRestringidas`. */
    @Value("${personas.lecturas.restringidas:false}")
    private boolean lecturasRestringidas;

    public Optional<Usuario> usuario(Long id) {
        if (lecturasRestringidas) rolSesionService.exigirDuenioORol(id, PersonaGraphQL.ROLES_LECTURA_PERSONAS);
        return service.findById(id);
    }

    public Usuario usuarioPorPersonaId(Long id) {
        if (lecturasRestringidas && !personaGraphQL.esPersonaPropia(id)) {
            rolSesionService.exigirRol(PersonaGraphQL.ROLES_LECTURA_PERSONAS);
        }
        return service.findByPersonaId(id);
    }

    public List<Usuario> usuarioSearch(String texto) {
        if (lecturasRestringidas) rolSesionService.exigirRol(PersonaGraphQL.ROLES_LECTURA_PERSONAS);
        return service.findbyIdOrPersona(texto);
    }

    /** El buscador acotado de usuarios, abierto a cualquier sesión (la pata local del buscador del desktop). */
    public List<UsuarioResumen> usuariosResumen(String texto) {
        boolean porDocumento = rolSesionService.tieneRol(PersonaGraphQL.ROLES_LECTURA_PERSONAS);
        return resumen.buscarUsuarios(texto, porDocumento).stream().map(UsuarioResumen::de)
                .collect(java.util.stream.Collectors.toList());
    }

    public List<Usuario> usuarios(int page, int size) {
        if (lecturasRestringidas) rolSesionService.exigirRol(PersonaGraphQL.ROLES_LECTURA_PERSONAS);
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
        rolSesionService.exigirRol(PersonaGraphQL.ROLES_LECTURA_PERSONAS);
        return service.existsByNickname(nickname);
    }

    public List<Usuario> usuariosActivos() {
        if (lecturasRestringidas) rolSesionService.exigirRol(PersonaGraphQL.ROLES_LECTURA_PERSONAS);
        return service.findAllActivos();
    }

    /** Cuentan todas las búsquedas; la similitud va con dos decimales, como en el central. */
    public UsuarioSimilitudResult usuarioPorEmbedding(List<Double> embedding, List<Integer> excludeIds) {
        if (lecturasRestringidas) rolSesionService.exigirRol(PersonaGraphQL.ROLES_LECTURA_PERSONAS);
        limiteBusquedaFacial.exigirDisponible();
        UsuarioSimilitudResult r = service.findUsuarioByEmbedding(embedding, excludeIds);
        if (r == null || r.getSimilitud() == null) return r;
        return new UsuarioSimilitudResult(r.getUsuario(), Math.round(r.getSimilitud() * 100.0) / 100.0);
    }

    /** Las fotos de un usuario: el titular, RRHH o ADMIN. A los demás, lista vacía (no error), como en el central. */
    public List<String> getUsuarioImages(Long id, String type) {
        if (!rolSesionService.esDuenioOTieneRol(id, "RRHH VER", "RRHH GESTIONAR")) return java.util.Collections.emptyList();
        return service.getUserImages(id, type);
    }

    public Boolean saveUsuarioImage(Long id, String type, String image, List<Double> embedding)
            throws java.io.IOException {
        rolSesionService.exigirAdmin();
        return service.saveUserImage(id, type, image, embedding);
    }
}
