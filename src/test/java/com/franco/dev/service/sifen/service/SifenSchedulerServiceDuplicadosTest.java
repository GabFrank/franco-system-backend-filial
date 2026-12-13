package com.franco.dev.service.sifen.service;

import com.franco.dev.domain.financiero.DocumentoElectronico;
import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.financiero.enums.EstadoDE;
import com.franco.dev.service.financiero.DocumentoElectronicoService;
import com.franco.dev.service.financiero.LoteDEService;
import com.roshka.sifen.core.beans.response.RespuestaConsultaDE;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Revisión de los DE que rebotaron con 1001/1002 por un reenvío (#309). */
class SifenSchedulerServiceDuplicadosTest {

    private static final Long SUCURSAL_PROPIA = 24L;

    private SifenService sifenService;
    private DocumentoElectronicoService documentos;
    private SifenSchedulerService scheduler;

    @BeforeEach
    void setUp() {
        sifenService = mock(SifenService.class);
        documentos = mock(DocumentoElectronicoService.class);
        scheduler = new SifenSchedulerService(sifenService, documentos, mock(LoteDEService.class), SUCURSAL_PROPIA);
    }

    @Test
    void consultaSoloLosPropiosConFactura() {
        DocumentoElectronico propio = duplicado(1L, SUCURSAL_PROPIA, true);
        DocumentoElectronico deNota = duplicado(2L, SUCURSAL_PROPIA, false);
        DocumentoElectronico otraSucursal = duplicado(3L, 7L, true);
        when(documentos.findRechazadosConCodigo(Arrays.asList("1001", "1002")))
                .thenReturn(Arrays.asList(propio, deNota, otraSucursal));
        RespuestaConsultaDE encontrado = respuesta("0422", "CDC encontrado");
        when(sifenService.consultarDE("CDC1")).thenReturn(encontrado);
        DocumentoElectronico aprobado = duplicado(1L, SUCURSAL_PROPIA, true);
        aprobado.setEstado(EstadoDE.APROBADO);
        when(documentos.findById(1L)).thenReturn(Optional.of(aprobado));

        scheduler.revisarDuplicados();

        verify(sifenService).consultarDE("CDC1");
        verify(sifenService, never()).consultarDE("CDC2");
        verify(sifenService, never()).consultarDE("CDC3");
        verify(documentos, never()).save(any());
    }

    /** 0420 no mueve un RECHAZADO: sin esto se lo consultaría en cada vuelta para siempre. */
    @Test
    void siSigueComoDuplicadoLlevaElCodigoDeLaConsulta() {
        DocumentoElectronico de = duplicado(1L, SUCURSAL_PROPIA, true);
        when(documentos.findRechazadosConCodigo(any())).thenReturn(Collections.singletonList(de));
        RespuestaConsultaDE noExiste = respuesta("0420", "Documento No Existe en SIFEN o ha sido Rechazado");
        when(sifenService.consultarDE("CDC1")).thenReturn(noExiste);
        when(documentos.findById(1L)).thenReturn(Optional.of(de));

        scheduler.revisarDuplicados();

        assertEquals("0420", de.getCodigoRespuestaSifen());
        assertEquals("Consulta por CDC: Documento No Existe en SIFEN o ha sido Rechazado", de.getMensajeRespuestaSifen());
        assertEquals(EstadoDE.RECHAZADO, de.getEstado());
        verify(documentos).save(de);
    }

    /** Con SIFEN caído cada consulta reintenta con espera: el primer error corta la vuelta. */
    @Test
    void unErrorCortaLaRevisionHastaLaVueltaSiguiente() {
        DocumentoElectronico uno = duplicado(1L, SUCURSAL_PROPIA, true);
        DocumentoElectronico dos = duplicado(2L, SUCURSAL_PROPIA, true);
        when(documentos.findRechazadosConCodigo(any())).thenReturn(Arrays.asList(uno, dos));
        when(sifenService.consultarDE("CDC1")).thenThrow(new RuntimeException("SIFEN no responde"));

        scheduler.revisarDuplicados();

        verify(sifenService, never()).consultarDE("CDC2");
        verify(documentos, never()).save(any());
    }

    /** 60 ajenos más viejos delante no tapan al propio, y por vuelta se consultan como mucho 50. */
    @Test
    void losAjenosNoTapanALosPropiosYElTopeEsDe50() {
        java.util.List<DocumentoElectronico> lista = new java.util.ArrayList<>();
        for (long i = 1; i <= 60; i++) {
            lista.add(duplicado(i, 7L, true));
        }
        for (long i = 100; i < 160; i++) {
            lista.add(duplicado(i, SUCURSAL_PROPIA, true));
        }
        when(documentos.findRechazadosConCodigo(any())).thenReturn(lista);
        RespuestaConsultaDE encontrado = respuesta("0422", "CDC encontrado");
        when(sifenService.consultarDE(anyString())).thenReturn(encontrado);

        scheduler.revisarDuplicados();

        verify(sifenService).consultarDE("CDC100");
        verify(sifenService, never()).consultarDE("CDC1");
        verify(sifenService, times(50)).consultarDE(anyString());
    }

    @Test
    void sinDuplicadosNoConsulta() {
        when(documentos.findRechazadosConCodigo(any())).thenReturn(Collections.emptyList());

        scheduler.revisarDuplicados();

        verify(sifenService, never()).consultarDE(anyString());
    }

    private static RespuestaConsultaDE respuesta(String codigo, String mensaje) {
        RespuestaConsultaDE r = mock(RespuestaConsultaDE.class);
        when(r.getdCodRes()).thenReturn(codigo);
        when(r.getdMsgRes()).thenReturn(mensaje);
        return r;
    }

    private static DocumentoElectronico duplicado(Long id, Long sucursalId, boolean conFactura) {
        DocumentoElectronico de = new DocumentoElectronico();
        de.setId(id);
        de.setSucursalId(sucursalId);
        de.setCdc("CDC" + id);
        de.setEstado(EstadoDE.RECHAZADO);
        de.setCodigoRespuestaSifen("1001");
        if (conFactura) {
            FacturaLegal factura = new FacturaLegal();
            factura.setId(id + 1000);
            de.setFacturaLegal(factura);
        }
        return de;
    }
}
