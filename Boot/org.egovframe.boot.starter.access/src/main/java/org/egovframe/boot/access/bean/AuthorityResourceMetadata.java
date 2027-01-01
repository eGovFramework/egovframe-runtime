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
package org.egovframe.boot.access.bean;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.egovframe.boot.access.service.EgovAccessService;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 사용자 권한 · URL 자원 목록을 보관하고 재적재하는 메타데이터 클래스.
 *
 * @author 유지보수
 * @version 5.1
 * <pre>
 * 개정이력(Modification Information)
 *
 * 수정일       수정자    수정내용
 * ------------------------------------------------------------
 * 2025.06.01   유지보수  최초 생성
 * 2026.10.23   유지보수  reload() 시 목록 참조를 원자적으로 교체
 * </pre>
 * @since 2025.06.01
 */
@Slf4j
public class AuthorityResourceMetadata {

    @Getter
    @Setter
    private static volatile List<Map<String, Object>> authorityList;
    @Getter
    @Setter
    private static volatile List<Map<String, Object>> resourceMap;

    // 목록이 static 이므로 재적재 순서도 목록과 함께 관리
    private static final AtomicLong STARTED_RELOADS = new AtomicLong();
    private static long appliedReload;

    private final TransactionSynchronization reloadAfterCommit = new TransactionSynchronization() {
        @Override
        public void afterCompletion(int status) {
            if (status == STATUS_COMMITTED) {
                try {
                    reloadNow();
                } catch (Exception e) {
                    // 커밋 후의 예외는 호출자에게 전달되지 않고 Spring 이 로그로 남김
                    throw new IllegalStateException("Access authorities could not be reloaded after commit", e);
                }
            }
        }
    };

    @Getter
    @Setter
    private EgovAccessService egovAccessService;

    public AuthorityResourceMetadata(List<Map<String, Object>> authorityList, List<Map<String, Object>> resourceMap) {
        AuthorityResourceMetadata.authorityList = authorityList;
        AuthorityResourceMetadata.resourceMap = resourceMap;
    }

    /** Spring 트랜잭션 안에서는 커밋이 확정된 뒤에만 최종 권한을 조회한다. */
    public void reload() throws Exception {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(reloadAfterCommit);
            return;
        }
        reloadNow();
    }

    private void reloadNow() throws Exception {
        long started = STARTED_RELOADS.incrementAndGet();
        // 두 목록을 모두 조회한 뒤 참조 교체 — 요청 처리 중이거나 조회에 실패해도 완전한 스냅샷만 노출
        List<Map<String, Object>> authorities = new ArrayList<>(egovAccessService.getAuthorityUser());
        List<Map<String, Object>> resources = new ArrayList<>(egovAccessService.getRoleAndUrl());
        synchronized (STARTED_RELOADS) {
            // 나중에 시작한 재적재가 먼저 끝났으면 이전에 읽은 권한으로 덮어쓰지 않음
            if (started < appliedReload) {
                return;
            }
            appliedReload = started;
            authorityList = authorities;
            resourceMap = resources;
        }
    }

}
