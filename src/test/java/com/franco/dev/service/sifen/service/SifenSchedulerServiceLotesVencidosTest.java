package com.franco.dev.service.sifen.service;

import com.franco.dev.domain.financiero.DocumentoElectronico;
import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.financiero.enums.EstadoDE;
import com.franco.dev.domain.financiero.enums.EstadoLoteDE;
import com.franco.dev.service.financiero.DocumentoElectronicoService;
import com.franco.dev.service.financiero.LoteDEService;
import com.roshka.sifen.core.beans.response.RespuestaConsultaDE;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** DE en EN_LOTE de lotes que pasaron las 48 h de consulta (0364): se consultan por CDC (#312). */
class SifenSchedulerServiceLotesVencidosTest {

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

    /** Busca lotes ERROR_PERMANENTE creados hace más de 48 h: uno más joven puede estar todavía en SIFEN. */
    @Test
    void pideSoloLotesErrorPermanenteDeMasDe48Horas() {
        when(documentos.findEnLoteConLoteEn(any(), any())).thenReturn(Collections.emptyList());
        LocalDateTime antes = LocalDateTime.now();

        scheduler.revisarLotesVencidos();

        ArgumentCaptor<LocalDateTime> corte = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(documentos).findEnLoteConLoteEn(eq(EstadoLoteDE.ERROR_PERMANENTE), corte.capture());
        long minutos = Duration.between(corte.getValue(), antes).toMinutes();
        assertTrue(minutos >= 48 * 60 - 1 && minutos <= 48 * 60, "corte a 48 h, fue " + minutos + " min");
        verify(sifenService, never()).consultarDE(anyString());
    }

    @Test
    void consultaSoloLosPropiosConFacturaYCdc() {
        DocumentoElectronico propio = enLote(1L, SUCURSAL_PROPIA, true);
        DocumentoElectronico deNota = enLote(2L, SUCURSAL_PROPIA, false);
        DocumentoElectronico otraSucursal = enLote(3L, 7L, true);
        DocumentoElectronico sinCdc = enLote(4L, SUCURSAL_PROPIA, true);
        sinCdc.setCdc(null);
        when(documentos.findEnLoteConLoteEn(any(), any())).thenReturn(Arrays.asList(propio, deNota, otraSucursal, sinCdc));
        RespuestaConsultaDE encontrado = respuesta("0422", "CDC encontrado");
        when(sifenService.consultarDE("CDC1")).thenReturn(encontrado);
        DocumentoElectronico aprobado = enLote(1L, SUCURSAL_PROPIA, true);
        aprobado.setEstado(EstadoDE.APROBADO);
        when(documentos.findById(1L)).thenReturn(Optional.of(aprobado));

        scheduler.revisarLotesVencidos();

        verify(sifenService, times(1)).consultarDE(anyString());
        verify(sifenService).consultarDE("CDC1");
        verify(documentos, never()).save(any());
    }

    /** Sin resolver, lleva la respuesta: el save mueve actualizadoEn y lo manda al final de la cola. Sigue con el resto. */
    @Test
    void siSigueEnLoteLlevaLaRespuestaYNoCortaLaVuelta() {
        DocumentoElectronico uno = enLote(1L, SUCURSAL_PROPIA, true);
        DocumentoElectronico dos = enLote(2L, SUCURSAL_PROPIA, true);
        // Ya revisado en una vuelta anterior con la misma respuesta: igual tiene que ir al final de la cola.
        uno.setMensajeRespuestaSifen("Consulta por CDC: 0999 Otro");
        LocalDateTime antes = LocalDateTime.now().minusDays(1);
        uno.setActualizadoEn(antes);
        when(documentos.findEnLoteConLoteEn(any(), any())).thenReturn(Arrays.asList(uno, dos));
        RespuestaConsultaDE raro = respuesta("0999", "Otro");
        when(sifenService.consultarDE(anyString())).thenReturn(raro);
        when(documentos.findById(1L)).thenReturn(Optional.of(uno));
        when(documentos.findById(2L)).thenReturn(Optional.of(dos));

        scheduler.revisarLotesVencidos();

        assertEquals(EstadoDE.EN_LOTE, uno.getEstado());
        assertEquals("Consulta por CDC: 0999 Otro", uno.getMensajeRespuestaSifen());
        assertTrue(uno.getActualizadoEn().isAfter(antes), "actualizadoEn rota aunque el mensaje no cambie");
        verify(documentos).save(uno);
        verify(documentos).save(dos);
    }

    @Test
    void unErrorCortaLaRevisionHastaLaVueltaSiguiente() {
        DocumentoElectronico uno = enLote(1L, SUCURSAL_PROPIA, true);
        DocumentoElectronico dos = enLote(2L, SUCURSAL_PROPIA, true);
        when(documentos.findEnLoteConLoteEn(any(), any())).thenReturn(Arrays.asList(uno, dos));
        when(sifenService.consultarDE("CDC1")).thenThrow(new RuntimeException("SIFEN no responde"));

        scheduler.revisarLotesVencidos();

        verify(sifenService, never()).consultarDE("CDC2");
        verify(documentos, never()).save(any());
    }

    @Test
    void losAjenosNoTapanALosPropiosYElTopeEsDe50() {
        List<DocumentoElectronico> lista = new ArrayList<>();
        for (long i = 1; i <= 60; i++) {
            lista.add(enLote(i, 7L, true));
        }
        for (long i = 100; i < 160; i++) {
            lista.add(enLote(i, SUCURSAL_PROPIA, true));
        }
        when(documentos.findEnLoteConLoteEn(any(), any())).thenReturn(lista);
        RespuestaConsultaDE encontrado = respuesta("0422", "CDC encontrado");
        when(sifenService.consultarDE(anyString())).thenReturn(encontrado);

        scheduler.revisarLotesVencidos();

        verify(sifenService).consultarDE("CDC100");
        verify(sifenService, never()).consultarDE("CDC1");
        verify(sifenService, times(50)).consultarDE(anyString());
    }

    private static RespuestaConsultaDE respuesta(String codigo, String mensaje) {
        RespuestaConsultaDE r = mock(RespuestaConsultaDE.class);
        when(r.getdCodRes()).thenReturn(codigo);
        when(r.getdMsgRes()).thenReturn(mensaje);
        return r;
    }

    private static DocumentoElectronico enLote(Long id, Long sucursalId, boolean conFactura) {
        DocumentoElectronico de = new DocumentoElectronico();
        de.setId(id);
        de.setSucursalId(sucursalId);
        de.setCdc("CDC" + id);
        de.setEstado(EstadoDE.EN_LOTE);
        if (conFactura) {
            FacturaLegal factura = new FacturaLegal();
            factura.setId(id + 1000);
            de.setFacturaLegal(factura);
        }
        return de;
    }
}
