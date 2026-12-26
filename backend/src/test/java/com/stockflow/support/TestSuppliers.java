package com.stockflow.support;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

public class TestSuppliers {

    private static final int[] FIRST_WEIGHTS = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] SECOND_WEIGHTS = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    private final RestClient client;
    private final JdbcClient jdbc;

    // o client precisa autenticar como ADMIN ou MANAGER
    public TestSuppliers(RestClient client, JdbcClient jdbc) {
        this.client = client;
        this.jdbc = jdbc;
    }

    public long create() {
        var legalName = "Fornecedor " + UUID.randomUUID().toString().substring(0, 8);
        client.post().uri("/api/v1/suppliers")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"legalName\": \"%s\", \"cnpj\": \"%s\"}".formatted(legalName, randomCnpj()))
                .retrieve()
                .toBodilessEntity();
        return jdbc.sql("SELECT id FROM suppliers WHERE legal_name = :name")
                .param("name", legalName)
                .query(Long.class)
                .single();
    }

    // insere direto no banco, para testes de MockMvc que não precisam passar pela API de fornecedores
    public static long insert(JdbcClient jdbc, boolean active) {
        return jdbc.sql("INSERT INTO suppliers (legal_name, cnpj, active) VALUES (:name, :cnpj, :active) RETURNING id")
                .param("name", "Fornecedor " + UUID.randomUUID())
                .param("cnpj", randomCnpj())
                .param("active", active)
                .query(Long.class)
                .single();
    }

    // desativa direto no banco para testes que precisam de fornecedor inativo sem passar pelas regras
    public void deactivate(long id) {
        jdbc.sql("UPDATE suppliers SET active = false WHERE id = :id").param("id", id).update();
    }

    // 14 dígitos com verificadores corretos, para os testes não repetirem CNPJ
    public static String randomCnpj() {
        var digits = new int[14];
        var random = ThreadLocalRandom.current();
        do {
            for (int i = 0; i < 12; i++) {
                digits[i] = random.nextInt(10);
            }
        } while (allEqual(digits, 12));
        digits[12] = verifier(digits, FIRST_WEIGHTS);
        digits[13] = verifier(digits, SECOND_WEIGHTS);
        var cnpj = new StringBuilder();
        for (int digit : digits) {
            cnpj.append(digit);
        }
        return cnpj.toString();
    }

    private static int verifier(int[] digits, int[] weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += digits[i] * weights[i];
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }

    private static boolean allEqual(int[] digits, int length) {
        for (int i = 1; i < length; i++) {
            if (digits[i] != digits[0]) {
                return false;
            }
        }
        return true;
    }
}
