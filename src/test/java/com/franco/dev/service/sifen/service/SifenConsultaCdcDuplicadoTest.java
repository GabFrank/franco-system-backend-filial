package com.franco.dev.service.sifen.service;

import com.franco.dev.domain.financiero.DocumentoElectronico;
import com.franco.dev.domain.financiero.enums.EstadoDE;
import com.franco.dev.service.financiero.DocumentoElectronicoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * Consulta por CDC de un DE que rebotó con 1001/1002 por un reenvío (#309): SIFEN responde 0422 con el DE y su
 * protocolo, sin el gResProc del documento. Tiene que quedar APROBADO con 0260, no con el 1001 ni con el 0600 de un
 * evento que venga en la respuesta.
 */
class SifenConsultaCdcDuplicadoTest {

    private static final String CDC = "01800994825005001005809722026121215227197427";

    /** Forma de la respuesta real de SIFEN del 13/12 a un 1001, sin los datos del documento. */
    private static final String RESPUESTA_0422 = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><env:Envelope "
            + "xmlns:env=\"http://www.w3.org/2003/05/soap-envelope\"><env:Header/><env:Body><ns2:rEnviConsDeResponse "
            + "xmlns:ns2=\"http://ekuatia.set.gov.py/sifen/xsd\"><ns2:dFecProc>2026-12-12T12:10:17-03:00</ns2:dFecProc>"
            + "<ns2:dCodRes>0422</ns2:dCodRes><ns2:dMsgRes>CDC encontrado</ns2:dMsgRes><ns2:xContenDE><rDE "
            + "xmlns=\"http://ekuatia.set.gov.py/sifen/xsd\"><DE Id=\"" + CDC + "\"></DE></rDE>"
            + "<dProtAut>3826136180</dProtAut><xContEv/></ns2:xContenDE></ns2:rEnviConsDeResponse></env:Body></env:Envelope>";

    private DocumentoElectronicoService documentos;
    private SifenService service;
    private DocumentoElectronico de;

    @BeforeEach
    void setUp() {
        documentos = mock(DocumentoElectronicoService.class);
        service = new SifenService(documentos, null, null, null, null, null, null, null, null);
        de = new DocumentoElectronico();
        de.setId(78664L);
        de.setCdc(CDC);
        de.setEstado(EstadoDE.RECHAZADO);
        de.setCodigoRespuestaSifen("1001");
        de.setMensajeRespuestaSifen("CDC duplicado");
        when(documentos.findByCdc(CDC)).thenReturn(Optional.of(de));
    }

    @Test
    void unDuplicadoQueSifenTieneAprobadoQuedaAprobadoCon0260() {
        ReflectionTestUtils.invokeMethod(service, "actualizarEstadoDesdeRespuesta", CDC, RESPUESTA_0422);

        assertEquals(EstadoDE.APROBADO, de.getEstado());
        assertEquals("0260", de.getCodigoRespuestaSifen());
        assertEquals("Aprobado", de.getMensajeRespuestaSifen());
        verify(documentos).save(de);
    }

    /** La respuesta con un evento de nominación trae un gResProc 0600: es del evento, no del documento. */
    @Test
    void conUnEventoEnLaRespuestaNoTomaElCodigoDelEvento() throws Exception {
        String xml = new String(Files.readAllBytes(Paths.get(
                "src/test/java/com/franco/dev/service/sifen/service/respuesta_de_con_nominacion.xml")), StandardCharsets.UTF_8);
        String cdc = "01800994825001001000006422025101310266529145";
        de.setCdc(cdc);
        when(documentos.findByCdc(cdc)).thenReturn(Optional.of(de));

        ReflectionTestUtils.invokeMethod(service, "actualizarEstadoDesdeRespuesta", cdc, xml);

        assertEquals(EstadoDE.APROBADO, de.getEstado());
        assertEquals("0260", de.getCodigoRespuestaSifen());
    }
}
