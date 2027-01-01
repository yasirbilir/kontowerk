/**
 * Account modülü: banka hesabı iş alanı.
 * <p>
 * İç yapı: {@code api} → {@code application} → {@code domain};
 * {@code infrastructure} ise application/domain portlarını dış teknolojilerle uygular.
 * Bağımlılık yönü her zaman içeriye, yani {@code domain}'e doğrudur.
 * <p>
 * Her hesap bir müşteriye aittir. Müşteri bilgisine {@code application} içindeki
 * {@code CustomerDirectory} portu üzerinden ulaşılır; {@code customer} modülünü yalnızca
 * {@code infrastructure} tanır. {@code customer} modülü bu modülü tanımaz.
 */
package de.kontower.kontower.account;
