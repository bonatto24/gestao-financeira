package com.gestaofinanceira.api;

/** Resposta que não é JSON (download de CSV, por exemplo). */
public record Arquivo(String nome, String tipo, byte[] dados) { }
