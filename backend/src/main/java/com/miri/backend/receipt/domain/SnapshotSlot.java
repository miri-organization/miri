package com.miri.backend.receipt.domain;

/**
 * 분석 상세의 두 벌(계약서 §1 {@code snapshot_slot}). {@code INITIAL}은 분석 성공 때의 최초본으로 바꾸지 않고, {@code CURRENT}는
 * 담당자 수정·재비교가 반영되는 최신본이다.
 */
public enum SnapshotSlot {

	INITIAL,

	CURRENT

}
