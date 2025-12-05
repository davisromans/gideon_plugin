// file: com/davintech/gideon/Contact.kt

package com.davintech.gideon

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "contacts")
data class Contact(
    @PrimaryKey val address: String,
    val customName: String,
    val lastKnownName: String
)