/*
 * Copyright 2026 Moedog
 *
 * This file is part of EhViewer
 *
 * EhViewer is free software: you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */
package com.hippo.ehviewer.dao

import com.hippo.ehviewer.client.data.BaseGalleryInfo
import com.hippo.ehviewer.client.data.GalleryInfo

internal fun BaseGalleryInfo.copyFrom(galleryInfo: GalleryInfo) {
    gid = galleryInfo.gid
    token = galleryInfo.token
    title = galleryInfo.title
    titleJpn = galleryInfo.titleJpn
    thumb = galleryInfo.thumb
    category = galleryInfo.category
    posted = galleryInfo.posted
    uploader = galleryInfo.uploader
    rating = galleryInfo.rating
    simpleTags = galleryInfo.simpleTags
    simpleLanguage = galleryInfo.simpleLanguage
}
