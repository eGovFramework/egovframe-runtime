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
package org.egovframe.rte.fdl.access.bean;

import org.egovframe.rte.fdl.access.service.EgovAccessService;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 권한 및 접근제한 정보를 매핑하는 클래스
 *
 * <p>Desc.: 권한 및 접근제한 정보를 매핑하는 클래스</p>
 *
 * @author 유지보수
 * @version 3.9
 * <pre>
 * 개정이력(Modification Information)
 *
 * 수정일		수정자				수정내용
 * ----------------------------------------------
 * 2019.10.01	유지보수            최초 생성
 * 2021.02.01   유지보수            권한재설정 수정
 * 2024.03.29   유지보수            권한재설정(reload() method) 수정
 * 2026.06.10   유지보수            reload() 동시성 개선(제자리 변이 → 참조 원자교체, volatile)
 * </pre>
 * @since 2019.10.01
 */
public class AuthorityResourceMetadata {

    private static volatile List<Map<String, Object>> authorityList;
    private static volatile List<Map<String, Object>> resourceMap;
    // 목록이 static이므로 재적재 순서도 인스턴스가 아니라 목록과 함께 관리
    private static final AtomicLong STARTED_RELOADS = new AtomicLong();
    private static long appliedReload;
    private final TransactionSynchronization reloadAfterCommit = new TransactionSynchronization() {
        @Override
        public void afterCompletion(int status) {
            if (status == STATUS_COMMITTED) {
                try {
                    reloadNow();
                } catch (Exception e) {
                    // 커밋 후의 예외는 호출자에게 전달되지 않고 Spring이 로그로 남김
                    throw new IllegalStateException("Access authorities could not be reloaded after commit", e);
                }
            }
        }
    };
    private EgovAccessService egovAccessService;

    public AuthorityResourceMetadata(List<Map<String, Object>> authorityList, List<Map<String, Object>> resourceMap) {
        AuthorityResourceMetadata.authorityList = authorityList;
        AuthorityResourceMetadata.resourceMap = resourceMap;
    }

    public static List<Map<String, Object>> getAuthorityList() {
        return authorityList;
    }

    public static List<Map<String, Object>> getResourceMap() {
        return resourceMap;
    }

    public void setEgovAccessService(EgovAccessService egovAccessService) {
        this.egovAccessService = egovAccessService;
    }

    /** Spring 트랜잭션 안에서는 커밋이 확정된 뒤에만 최종 권한을 조회합니다. */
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
        // 두 목록을 모두 조회한 뒤 새 리스트로 교체 : 조회 중 ConcurrentModificationException·부분 상태 방지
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
