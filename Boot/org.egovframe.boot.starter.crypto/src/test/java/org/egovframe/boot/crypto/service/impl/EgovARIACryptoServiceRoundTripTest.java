/*
 * Copyright 2009-2026 MOIS(Ministry of the Interior and Safety).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.egovframe.boot.crypto.service.impl;

import org.egovframe.boot.crypto.EgovPasswordEncoder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/** 암호화한 데이터를 잘림 없이 복호화하고 기존 암호문과 호환되는지 확인한다. */
class EgovARIACryptoServiceRoundTripTest {

    private static final String KEY = "key";

    private EgovARIACryptoServiceImpl service;

    @BeforeEach
    void createService() {
        EgovPasswordEncoder encoder = new EgovPasswordEncoder();
        encoder.setAlgorithm("SHA-256");
        encoder.setHashedPassword(encoder.encryptPassword(KEY));
        service = new EgovARIACryptoServiceImpl();
        service.setPasswordEncoder(encoder);
    }

    @ParameterizedTest
    @ValueSource(ints = {15, 16, 17, 32, 48})
    void keepsEveryByteRegardlessOfTail(int length) {
        for (int zeros = 0; zeros < Math.min(length, 17); zeros++) {
            for (int last = 0; last < 256; last++) {
                byte[] data = new byte[length];
                Arrays.fill(data, (byte) 'A');
                Arrays.fill(data, length - 1 - zeros, length, (byte) 0);
                data[length - 1] = (byte) last;

                assertThat(roundTrip(data)).as("zeros=%d last=%d", zeros, last).isEqualTo(data);
            }
        }
    }

    @Test
    void keepsEmptyData() {
        assertThat(roundTrip(new byte[0])).isEmpty();
    }

    @Test
    void keepsEmptyFile(@TempDir Path directory) throws Exception {
        Path source = Files.createFile(directory.resolve("source"));
        Path encrypted = directory.resolve("encrypted");
        Path decrypted = directory.resolve("decrypted");

        service.encrypt(source.toFile(), KEY, encrypted.toFile());
        service.decrypt(encrypted.toFile(), KEY, decrypted.toFile());

        assertThat(decrypted).exists().isEmptyFile();
    }

    /** 이전 버전이 만든 암호문은 그대로 복호화되고, 잘리지 않던 데이터의 암호문도 바뀌지 않아야 한다. */
    @ParameterizedTest
    @CsvSource({
            "전자정부, eff00d1c58c4b7bcda976f4ba3487152",
            "0123456789abcdef, a91409293917576380183fe7cb610bf5",
            "0123456789abcdef0123456789abcde, a91409293917576380183fe7cb610bf51b32be83df3c5a4cd153099d6d1a3417"
    })
    void staysCompatibleWithExistingCiphertext(String text, String ciphertext) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        byte[] existing = HexFormat.of().parseHex(ciphertext);

        assertThat(service.decrypt(existing, KEY)).isEqualTo(data);
        assertThat(service.encrypt(data, KEY)).isEqualTo(existing);
    }

    private byte[] roundTrip(byte[] data) {
        return service.decrypt(service.encrypt(data, KEY), KEY);
    }
}
