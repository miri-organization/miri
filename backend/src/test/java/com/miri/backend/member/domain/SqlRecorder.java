package com.miri.backend.member.domain;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.hibernate.resource.jdbc.spi.StatementInspector;

/**
 * Hibernate가 실제로 실행한 SQL을 테스트에서 확인하기 위한 기록기.
 */
public class SqlRecorder implements StatementInspector {

	private static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();

	@Override
	public String inspect(String sql) {
		STATEMENTS.add(sql);
		return sql;
	}

	static void clear() {
		STATEMENTS.clear();
	}

	static List<String> statements() {
		return List.copyOf(STATEMENTS);
	}

}
