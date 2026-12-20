-- =============================================================
-- IT 运维工单智能 Agent —— 数据库初始化脚本（手工重建用）
-- MySQL 8.0 / utf8mb4
-- 执行方式：mysql -uroot -p123456 < sql/schema.sql
-- 说明：正式结构变更由 backend/src/main/resources/db/migration 下的 Flyway 脚本管理，
--       本文件仅用于本地彻底重建数据库，两者需保持字段一致。
-- =============================================================

CREATE DATABASE IF NOT EXISTS itops_agent
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE itops_agent;

-- 先删后建，保证脚本可重复执行（开发环境使用）
DROP TABLE IF EXISTS ai_chat_log;
DROP TABLE IF EXISTS kb_chunk;
DROP TABLE IF EXISTS kb_document;
DROP TABLE IF EXISTS ticket_comment;
DROP TABLE IF EXISTS ticket;
DROP TABLE IF EXISTS sys_user;

-- -------------------------------------------------------------
-- 用户表
-- -------------------------------------------------------------
CREATE TABLE sys_user (
  id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  username    VARCHAR(50)  NOT NULL                COMMENT '登录账号',
  password    VARCHAR(100) NOT NULL                COMMENT 'BCrypt 加密后的密码',
  real_name   VARCHAR(50)           DEFAULT NULL   COMMENT '姓名',
  role        VARCHAR(20)  NOT NULL DEFAULT 'EMPLOYEE' COMMENT '角色：ADMIN 管理员 / AGENT 运维 / EMPLOYEE 员工',
  email       VARCHAR(100)          DEFAULT NULL   COMMENT '邮箱',
  status      TINYINT      NOT NULL DEFAULT 1      COMMENT '状态：1 启用 / 0 禁用',
  create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除：0 未删 / 1 已删',
  PRIMARY KEY (id),
  UNIQUE KEY uk_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '系统用户';

-- -------------------------------------------------------------
-- 工单表
-- -------------------------------------------------------------
CREATE TABLE ticket (
  id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  ticket_no   VARCHAR(32)  NOT NULL                COMMENT '工单编号，如 TK202611240001',
  request_id  VARCHAR(64)           DEFAULT NULL   COMMENT '幂等键，AI 建单用于防重复提交',
  title       VARCHAR(200) NOT NULL                COMMENT '标题',
  content     TEXT         NOT NULL                COMMENT '问题描述',
  category    VARCHAR(30)  NOT NULL DEFAULT 'OTHER' COMMENT '分类：NETWORK 网络 / HARDWARE 硬件 / SOFTWARE 软件 / ACCOUNT 账号 / OTHER 其他',
  priority    VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM' COMMENT '优先级：LOW / MEDIUM / HIGH / URGENT',
  status      VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING 待处理 / IN_PROGRESS 处理中 / RESOLVED 已解决 / CLOSED 已关闭',
  creator_id  BIGINT       NOT NULL                COMMENT '创建人',
  assignee_id BIGINT                DEFAULT NULL   COMMENT '处理人',
  ai_summary  VARCHAR(500)          DEFAULT NULL   COMMENT 'AI 生成的摘要',
  ai_category VARCHAR(30)           DEFAULT NULL   COMMENT 'AI 建议分类',
  resolve_time DATETIME             DEFAULT NULL   COMMENT '解决时间',
  create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除',
  PRIMARY KEY (id),
  UNIQUE KEY uk_ticket_no (ticket_no),
  UNIQUE KEY uk_ticket_request (request_id),
  KEY idx_creator (creator_id),
  KEY idx_assignee (assignee_id),
  KEY idx_status (status),
  KEY idx_create_time (create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '工单';

-- -------------------------------------------------------------
-- 工单沟通记录（含 AI 回复、状态变更）
-- -------------------------------------------------------------
CREATE TABLE ticket_comment (
  id          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  ticket_id   BIGINT      NOT NULL                COMMENT '所属工单',
  user_id     BIGINT      NOT NULL                COMMENT '发言用户，0 表示 AI',
  content     TEXT        NOT NULL                COMMENT '内容',
  type        VARCHAR(20) NOT NULL DEFAULT 'COMMENT' COMMENT '类型：COMMENT 人工回复 / AI AI 回复 / STATUS 状态变更',
  create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_ticket (ticket_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '工单沟通记录';

-- -------------------------------------------------------------
-- 知识库文档
-- -------------------------------------------------------------
CREATE TABLE kb_document (
  id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  title       VARCHAR(200) NOT NULL                COMMENT '文档标题',
  content     LONGTEXT     NOT NULL                COMMENT '原文内容',
  category    VARCHAR(30)  NOT NULL DEFAULT 'OTHER' COMMENT '分类',
  source      VARCHAR(200)          DEFAULT NULL   COMMENT '来源，如「运维手册-网络篇」',
  chunk_count INT          NOT NULL DEFAULT 0      COMMENT '切片数量',
  create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted     TINYINT      NOT NULL DEFAULT 0      COMMENT '逻辑删除',
  PRIMARY KEY (id),
  KEY idx_category (category)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '知识库文档';

-- -------------------------------------------------------------
-- 知识库切片（向量本身存 Milvus，这里保留文本便于回溯与展示引用）
-- -------------------------------------------------------------
CREATE TABLE kb_chunk (
  id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  doc_id      BIGINT       NOT NULL                COMMENT '所属文档',
  chunk_index INT          NOT NULL                COMMENT '切片序号，从 0 开始',
  content     TEXT         NOT NULL                COMMENT '切片文本',
  vector_id   VARCHAR(64)  NOT NULL                COMMENT 'Milvus 中的主键',
  create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_vector_id (vector_id),
  KEY idx_doc (doc_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '知识库切片';

-- -------------------------------------------------------------
-- AI 调用日志（便于统计与降级排查）
-- -------------------------------------------------------------
CREATE TABLE ai_chat_log (
  id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  request_id  VARCHAR(64)  NOT NULL                COMMENT '请求唯一标识',
  user_id     BIGINT                DEFAULT NULL   COMMENT '用户',
  ticket_id   BIGINT                DEFAULT NULL   COMMENT '关联工单',
  question    TEXT         NOT NULL                COMMENT '提问',
  answer      TEXT                  DEFAULT NULL   COMMENT '回答',
  tools_used  VARCHAR(200)          DEFAULT NULL   COMMENT '调用的工具，逗号分隔',
  degraded    TINYINT      NOT NULL DEFAULT 0      COMMENT '是否降级：0 否 / 1 是',
  latency_ms  INT          NOT NULL DEFAULT 0      COMMENT '耗时（毫秒）',
  create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_request_id (request_id),
  KEY idx_create_time (create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 调用日志';
