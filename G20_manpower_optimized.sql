CREATE DATABASE IF NOT EXISTS `G20_manpower`;
USE `G20_manpower`;

-- 1. Normalization Lookups
CREATE TABLE `work_categories` (
  `category_name` VARCHAR(50) NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

CREATE TABLE `localities` (
  `loc_id` INT AUTO_INCREMENT PRIMARY KEY,
  `brgycode` VARCHAR(12) NOT NULL,
  `brgyname` VARCHAR(100) NOT NULL,
  `citycode` VARCHAR(12) NOT NULL,
  `cityname` VARCHAR(100) NOT NULL,
  UNIQUE KEY `uq_locality` (`brgycode`, `citycode`)
) ENGINE=InnoDB;

-- 2. Core Entities
CREATE TABLE `workers` (
 `work_no` VARCHAR(16) NOT NULL PRIMARY KEY,
 `lastname` VARCHAR(80) NOT NULL,
 `frstname` VARCHAR(100) NOT NULL,
 `address` VARCHAR(200) NOT NULL,
 `loc_id` INT NOT NULL,
 `phone` VARCHAR(30) NULL,
 `category_name` VARCHAR(50) NOT NULL,
 `workstat` ENUM('Available','OnAssignment','Unavailable','Inactive') NOT NULL DEFAULT 'Available',
 `regdate` DATE NOT NULL,
 CONSTRAINT `fk_worker_loc` FOREIGN KEY (`loc_id`) REFERENCES `localities` (`loc_id`) ON DELETE RESTRICT,
 CONSTRAINT `fk_worker_cat` FOREIGN KEY (`category_name`) REFERENCES `work_categories` (`category_name`) ON DELETE RESTRICT,
 KEY `ix_worker_name` (`lastname`, `frstname`)
) ENGINE=InnoDB;

CREATE TABLE `clients` (
 `clientno` VARCHAR(16) NOT NULL PRIMARY KEY,
 `cliname` VARCHAR(150) NOT NULL,
 `address` VARCHAR(200) NOT NULL,
 `loc_id` INT NOT NULL,
 `contact` VARCHAR(120) NOT NULL,
 `phone` VARCHAR(30) NULL,
 `regdate` DATE NOT NULL,
 `clistat` ENUM('Active','OnHold','Inactive') NOT NULL DEFAULT 'Active',
 CONSTRAINT `fk_client_loc` FOREIGN KEY (`loc_id`) REFERENCES `localities` (`loc_id`) ON DELETE RESTRICT,
 KEY `ix_client_name` (`cliname`)
) ENGINE=InnoDB;

CREATE TABLE `requests` (
 `req_no` VARCHAR(24) NOT NULL PRIMARY KEY,
 `clientno` VARCHAR(16) NOT NULL,
 `cliref` VARCHAR(60) NOT NULL,
 `received` DATETIME NOT NULL,
 `category_name` VARCHAR(50) NOT NULL,
 `workdesc` VARCHAR(500) NOT NULL,
 `worksite` VARCHAR(200) NOT NULL,
 `slots` SMALLINT UNSIGNED NOT NULL,
 `startdt` DATE NOT NULL,
 `reqstat` ENUM('Open','Paused','Closed','Cancelled') NOT NULL DEFAULT 'Open',
 `reqtype` ENUM('FixedTerm','Ongoing') NOT NULL,
 `remarks` VARCHAR(500) NULL,
 CONSTRAINT `uq_client_req` UNIQUE (`clientno`,`cliref`),
 CONSTRAINT `fk_req_client` FOREIGN KEY (`clientno`) REFERENCES `clients` (`clientno`) ON DELETE RESTRICT,
 CONSTRAINT `fk_req_cat` FOREIGN KEY (`category_name`) REFERENCES `work_categories` (`category_name`) ON DELETE RESTRICT,
 KEY `ix_req_received` (`received`)
) ENGINE=InnoDB;

-- 3. Request Subtypes
CREATE TABLE `fixed_term_requests` (
 `req_no` VARCHAR(24) NOT NULL PRIMARY KEY,
 `endplan` DATE NOT NULL,
 `projref` VARCHAR(60) NOT NULL,
 CONSTRAINT `fk_fixed_req` FOREIGN KEY (`req_no`) REFERENCES `requests` (`req_no`) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE `ongoing_requests` (
 `req_no` VARCHAR(24) NOT NULL PRIMARY KEY,
 `revdays` SMALLINT UNSIGNED NOT NULL,
 `nextrev` DATE NOT NULL,
 CONSTRAINT `fk_ongoing_req` FOREIGN KEY (`req_no`) REFERENCES `requests` (`req_no`) ON DELETE CASCADE
) ENGINE=InnoDB;

-- 4. Operational Tables
CREATE TABLE `extensions` (
 `req_no` VARCHAR(24) NOT NULL,
 `ext_no` SMALLINT UNSIGNED NOT NULL,
 `authdate` DATE NOT NULL,
 `authref` VARCHAR(60) NOT NULL UNIQUE,
 `prevend` DATE NOT NULL,
 `newend` DATE NOT NULL,
 `reason` VARCHAR(500) NOT NULL,
 PRIMARY KEY (`req_no`,`ext_no`),
 CONSTRAINT `fk_ext_req` FOREIGN KEY (`req_no`) REFERENCES `fixed_term_requests` (`req_no`) ON DELETE RESTRICT
) ENGINE=InnoDB;

CREATE TABLE `deployments` (
 `dep_no` VARCHAR(24) NOT NULL PRIMARY KEY,
 `work_no` VARCHAR(16) NOT NULL,
 `req_no` VARCHAR(24) NOT NULL,
 `assigned` DATE NOT NULL,
 `planfrom` DATE NOT NULL,
 `planto` DATE NULL,
 `started` DATE NULL,
 `ended` DATE NULL,
 `depstat` ENUM('Planned','Active','Ended','Cancelled') NOT NULL DEFAULT 'Planned',
 `remarks` VARCHAR(500) NULL,
 CONSTRAINT `fk_dep_worker` FOREIGN KEY (`work_no`) REFERENCES `workers` (`work_no`) ON DELETE RESTRICT,
 CONSTRAINT `fk_dep_req` FOREIGN KEY (`req_no`) REFERENCES `requests` (`req_no`) ON DELETE RESTRICT,
 KEY `ix_dep_dates` (`started`, `ended`)
) ENGINE=InnoDB;

CREATE TABLE `attendance` (
 `dep_no` VARCHAR(24) NOT NULL,
 `workdate` DATE NOT NULL,
 `attstat` ENUM('Present','Absent','Leave') NOT NULL,
 `hours` DECIMAL(5,2) NOT NULL,
 `recorddt` DATE NOT NULL,
 `recordby` VARCHAR(120) NOT NULL,
 `remarks` VARCHAR(500) NULL,
 PRIMARY KEY (`dep_no`,`workdate`),
 CONSTRAINT `fk_att_dep` FOREIGN KEY (`dep_no`) REFERENCES `deployments` (`dep_no`) ON DELETE RESTRICT,
 KEY `ix_att_workdate` (`workdate`, `attstat`)
) ENGINE=InnoDB;