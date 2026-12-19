package com.mistbell.tavern.data.backup

/**
 * 备份要读的那些表。
 *
 * 为什么自己定一个窄接口，而不是把九个 DAO 塞进来：
 * 备份只关心「把本机的故事整份读出来」，不关心 Room 怎么查。
 * 定一个窄端口，单测就能用手写假实现接进来，不必为每个 DAO 写一份假。
 */
interface BackupStore {
    /**
     * 读出本机现在的全部故事数据。
     *
     * 返回的是备份形状，id 是本机当前的 id。
     * 恢复时按新插入的行重映射，所以这里的 id 只在这一步有意义。
     */
    suspend fun snapshot(): BackupPayload
}
