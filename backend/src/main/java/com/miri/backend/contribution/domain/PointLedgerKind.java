package com.miri.backend.contribution.domain;

/** 포인트 원장 종류(설계 §5). 가용 잔액 변화는 WELCOME +5, RESERVE −1, CAPTURE 0, RETURN +1, EARN +1이다. */
public enum PointLedgerKind {

	WELCOME,
	RESERVE,
	CAPTURE,
	RETURN,
	EARN

}
