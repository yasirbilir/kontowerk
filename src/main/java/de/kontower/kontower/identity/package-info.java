/**
 * Identity modülü: uygulamaya giriş yapan kullanıcılar, kayıt ve giriş işlemleri.
 * <p>
 * Kullanıcı bir giriş kimliğidir, müşteri değildir: müşteriye yalnızca {@code UUID} ile başvurur.
 * İç yapı diğer modüllerle aynıdır. {@code customer} modülünü yalnızca {@code infrastructure}
 * tanır; {@code customer} ve {@code account} modülleri bu modülü tanımaz.
 */
package de.kontower.kontower.identity;
