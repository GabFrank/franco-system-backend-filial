package com.franco.dev.repository.personas;

import com.franco.dev.domain.personas.Persona;
import com.franco.dev.domain.personas.Usuario;
import com.franco.dev.repository.HelperRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface UsuarioRepository extends HelperRepository<Usuario, Long> {

    /** Buscador acotado: id de usuario o de persona exacto, nickname o nombre parcial, documento completo. */
    @Query("select u from Usuario u join u.persona p " +
            "where u.id = :id or p.id = :id " +
            "or UPPER(u.nickname) like :like escape '!' or UPPER(p.nombre) like :like escape '!' " +
            "or p.documento = :documento " +
            "order by p.nombre, u.id")
    List<Usuario> buscarResumen(@org.springframework.data.repository.query.Param("id") Long id,
                                @org.springframework.data.repository.query.Param("like") String like,
                                @org.springframework.data.repository.query.Param("documento") String documento,
                                org.springframework.data.domain.Pageable pageable);

    default Class<Usuario> getEntityClass() {
        return Usuario.class;
    }

    Usuario findByPersonaId(Long id);

    @Query("select u from Usuario u " +
            "join u.persona p " +
            "where CAST(u.id as text) like %?1% or UPPER(p.nombre) like %?1% or UPPER(u.nickname) like %?1%")
    public List<Usuario> findbyIdOrPersona(String texto);

    public boolean existsByEmail(String email);

    public boolean existsByNickname(String nickname);
    
    public boolean existsByNicknameIgnoreCase(String nickname);

    public Optional<Usuario> findByNicknameIgnoreCase(String nickname);

    public Optional<Usuario> findByEmail(String email);

    @Query("select u from Usuario u " +
            "join u.persona p " +
            "where u.activo = true " +
            "order by p.nombre asc")
    List<Usuario> findAllActivos();

}
