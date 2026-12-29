package xyz.nulldev.ts.config

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

/** Where everything is kept, given to Java as `-Dsuwayomi.rootDir=<folder>`. */
val ApplicationRootDir: String
    get() = requireNotNull(System.getProperty("suwayomi.rootDir")) { "Missing setting \"suwayomi.rootDir\"" }
